package com.audiocat.files

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.audiocat.R
import com.audiocat.data.db.Track

/**
 * Opens the device's file manager on a file or a folder.
 *
 * The app hands the platform a content uri it is allowed to share: the media
 * store uri of the file, or the uri of a folder the media store knows. A uri
 * the app has no access to would only crash the launch.
 *
 * A content uri can be opened by half the apps on a phone, so a chooser that
 * lists every one of them is no help to someone who wants to see their files.
 * The chooser therefore shows the apps that are file managers, and only those.
 */
object FileManagerLauncher {

    /** MediaStore volume that holds the shared collection. */
    private const val EXTERNAL_VOLUME = "external"

    /** Mime type a file manager expects for a directory. */
    private const val FOLDER_TYPE = "resource/folder"

    /** The type the platform gives a directory in the documents provider. */
    private const val DOCUMENT_FOLDER_TYPE = "vnd.android.document/directory"

    /** The authority that addresses the shared storage as documents. */
    private const val DOCUMENTS_AUTHORITY = "com.android.externalstorage.documents"

    /** Tag for the log line about a file nothing can open. */
    private const val TAG = "FileManagerLauncher"

    /**
     * Words that mark an app as a file manager.
     *
     * The name is the only thing the platform offers to tell one app from
     * another, and every file manager on a phone carries one of these in its
     * package name or in the name the user sees.
     */
    private val FILE_MANAGER_HINTS = listOf("file", "explorer", "manager", "document")

    /**
     * Opens the folder that holds [folderPath].
     *
     * @return false when the folder has no uri a file manager could open.
     */
    fun openFolder(context: Context, folderPath: String): Boolean {
        val folder = folderPath.substringBeforeLast('/', "").ifBlank { folderPath }
        val uri = folderUri(context, folder) ?: return false
        // The folder type comes first: a file manager that knows folders
        // should have it. The wide type is the last resort, for the managers
        // that open anything the platform can hand them.
        return launch(context, uri, listOf(FOLDER_TYPE, DOCUMENT_FOLDER_TYPE, ANY_TYPE))
    }

    /**
     * Opens [track] itself in the file manager.
     *
     * @return false when the file has no content uri, or nothing can show it.
     */
    fun openTrack(context: Context, track: Track): Boolean {
        val uri = track.uri.takeIf { it.startsWith("content://") }?.let(Uri::parse)
            ?: mediaStoreUri(context, track.path)
            ?: return false
        return launch(context, uri, listOf(track.mimeType ?: ANY_TYPE, ANY_TYPE))
    }

    /**
     * The uri of a directory, or null when there is none.
     *
     * The media store only indexes directories for apps that may see the whole
     * volume, so the documents provider is the fallback: its tree uri is the
     * one every file manager understands.
     */
    private fun folderUri(context: Context, folder: String): Uri? =
        directoryUri(context, folder) ?: documentsUri(folder)

    /** The media store uri of a directory, or null when it has none. */
    private fun directoryUri(context: Context, folder: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val collection = MediaStore.Files.getContentUri(EXTERNAL_VOLUME)
        val projection = arrayOf(MediaStore.Files.FileColumns._ID)
        val selection = MediaStore.Files.FileColumns.RELATIVE_PATH + " = ? AND " +
            MediaStore.Files.FileColumns.MIME_TYPE + " = ?"
        val arguments = arrayOf("$folder/", DIRECTORY_MIME_TYPE)
        val id = context.contentResolver
            .query(collection, projection, selection, arguments, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
        return id?.let { ContentUris.withAppendedId(collection, it) }
    }

    /** The tree uri of a folder in the shared storage. */
    private fun documentsUri(folder: String): Uri? {
        val relative = folder.removePrefix("/storage/emulated/0/").trim('/')
        if (relative.isEmpty()) return null
        val documentId = "primary:$relative"
        return Uri.parse("$DOCUMENTS_AUTHORITY/tree/${Uri.encode(documentId)}")
    }

    /** Content uri of a file, looked up by its path. */
    private fun mediaStoreUri(context: Context, path: String): Uri? {
        val collection = MediaStore.Files.getContentUri(EXTERNAL_VOLUME)
        val projection = arrayOf(MediaStore.Files.FileColumns._ID)
        val selection = MediaStore.Files.FileColumns.DATA + " = ?"
        val id = context.contentResolver
            .query(collection, projection, selection, arrayOf(path), null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else null
            }
            ?: return null
        return ContentUris.withAppendedId(collection, id)
    }

    /**
     * Shows [uri] in whatever app claims it.
     *
     * The types are tried in order and the first one something answers to
     * wins. A missing app and a uri the platform refuses to grant are both
     * ordinary outcomes here, not crashes: the caller shows a message instead.
     */
    private fun launch(context: Context, uri: Uri, types: List<String>): Boolean {
        for (type in types) {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val managers = fileManagers(context, intent)
            if (managers.isEmpty()) continue
            // The chooser starts with one app and lists the others beside it,
            // so the user sees a short list of file managers and not half the
            // apps on the phone.
            val chooser = Intent.createChooser(
                managers.first(),
                context.getString(R.string.action_open_files),
            )
            if (managers.size > 1) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, managers.drop(1).toTypedArray())
            }
            try {
                context.startActivity(chooser)
                return true
            } catch (error: ActivityNotFoundException) {
                Log.w(TAG, "no app can open " + uri, error)
            } catch (error: SecurityException) {
                Log.w(TAG, "no access to " + uri, error)
            }
        }
        return false
    }

    /**
     * The apps that can open [intent] and are file managers.
     *
     * Everything else that answers to a content uri - a map, a messenger, a
     * printer - is left out: the user asked for their files, not for a list of
     * everything that happens to read files.
     */
    private fun fileManagers(context: Context, intent: Intent): List<Intent> {
        val matches = context.packageManager.queryIntentActivities(intent, 0)
        return matches
            .filter { match -> isFileManager(context, match) }
            .map { match -> intentFor(intent, match) }
    }

    /** True when [match] looks like an app whose job is showing files. */
    private fun isFileManager(context: Context, match: ResolveInfo): Boolean {
        val label = match.activityInfo.loadLabel(context.packageManager)?.toString().orEmpty()
        val name = match.activityInfo.packageName
        return FILE_MANAGER_HINTS.any { hint ->
            name.contains(hint, ignoreCase = true) || label.contains(hint, ignoreCase = true)
        }
    }

    /** The same intent, pointed at one specific app. */
    private fun intentFor(intent: Intent, match: ResolveInfo): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(intent.data, intent.type)
            .setPackage(match.activityInfo.packageName)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** The type the media store gives a directory. */
    private const val DIRECTORY_MIME_TYPE = "vnd.android.document/directory"

    /** The type that asks for any file at all. */
    private const val ANY_TYPE = "*/*"
}
