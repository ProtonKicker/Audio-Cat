package com.audiocat.files

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.audiocat.data.db.Track

/**
 * Opens the device's file manager on a file or a folder.
 *
 * The app hands the platform a content uri it is allowed to share: the media
 * store uri of the file, or the uri of a folder the media store knows. Both
 * are readable by the app, so the file manager receives a grant it can use.
 * A uri the app has no access to would only crash the launch.
 */
object FileManagerLauncher {

    /** MediaStore volume that holds the shared collection. */
    private const val EXTERNAL_VOLUME = "external"

    /** Mime type a file manager expects for a directory. */
    private const val FOLDER_TYPE = "resource/folder"

    /** Tag for the log line about a file nothing can open. */
    private const val TAG = "FileManagerLauncher"

    /**
     * Opens the folder that holds [folderPath].
     *
     * @return false when the folder is not one the media store can address.
     */
    fun openFolder(context: Context, folderPath: String): Boolean {
        val folder = folderPath.substringBeforeLast('/', "").ifBlank { folderPath }
        val uri = directoryUri(context, folder) ?: return false
        return launch(context, uri, FOLDER_TYPE)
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
        return launch(context, uri, track.mimeType ?: "*/*")
    }

    /**
     * The media store uri of a directory, or null when it has none.
     *
     * Directories are only indexed for apps that may see the whole volume, so
     * this is often null - the caller then opens the file itself.
     */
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
     * Shows [uri] in whatever app claims that type.
     *
     * A missing app and a uri the platform refuses to grant are both ordinary
     * outcomes here, not crashes: the caller shows a message instead.
     */
    private fun launch(context: Context, uri: Uri, type: String): Boolean = try {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
        true
    } catch (error: ActivityNotFoundException) {
        Log.w(TAG, "no app can open " + uri, error)
        false
    } catch (error: SecurityException) {
        Log.w(TAG, "no access to " + uri, error)
        false
    }

    /** The mime type the media store gives a directory. */
    private const val DIRECTORY_MIME_TYPE = "vnd.android.document/directory"
}
