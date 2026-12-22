package com.audiocat.scanner

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File

/**
 * Reads the device's media store.
 *
 * Three collections are read. The audio and video ones hold what the platform
 * recognises as media. The downloads collection holds the rest of what the
 * user has: a browser or a file manager puts an unfamiliar format there, and
 * without it the library would never even list it.
 */
internal class MediaStoreReader(private val context: Context) {

    /** Every playable file the platform knows about, media first. */
    fun read(): List<ScanCandidate> {
        val results = LinkedHashMap<String, ScanCandidate>()
        readCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, results)
        readCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, results)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            readDownloads(results)
        }
        return results.values.toList()
    }

    /**
     * Reads the downloads collection, which is not a media collection.
     *
     * The platform refuses the display name column there, so the file name
     * comes from the path instead. The collection is optional in every sense:
     * a device that refuses it must still be able to scan its music.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun readDownloads(into: MutableMap<String, ScanCandidate>) {
        readCollection(MediaStore.Downloads.EXTERNAL_CONTENT_URI, into)
    }

    private fun readCollection(collection: Uri, into: MutableMap<String, ScanCandidate>) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
        )

        queryCollection(context.contentResolver, collection, projection)?.use { cursor ->
            val columns = Columns(cursor)
            while (cursor.moveToNext()) {
                val candidate = columns.read(cursor, collection) ?: continue
                // The first collection that knows a file wins: the audio
                // collection carries the better uri and the real tags.
                if (candidate.path !in into) into[candidate.path] = candidate
            }
        }
    }

    /**
     * Runs a query, falling back to a smaller column set.
     *
     * MediaProvider rejects a projection it does not know with an
     * IllegalArgumentException, which would otherwise take the whole scan
     * down over one collection.
     */
    private fun queryCollection(
        resolver: ContentResolver,
        collection: Uri,
        projection: Array<String>,
    ): Cursor? {
        val reduced = projection.filterNot { it == MediaStore.MediaColumns.DISPLAY_NAME }
        for (columns in listOf(projection, reduced.toTypedArray())) {
            try {
                resolver.query(collection, columns, null, null, null)?.let { return it }
            } catch (error: IllegalArgumentException) {
                Log.w(TAG, "column set rejected by $collection", error)
            }
        }
        return null
    }

    /** The columns of one media store row, and how to read a candidate from it. */
    private class Columns(cursor: Cursor) {

        private val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        private val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
        private val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
        private val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        private val modIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
        private val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
        private val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
        private val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
        private val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
        // Audio-only columns: absent from the video collection, which is why
        // every read below goes through the index-guarding getStringOrNull.
        private val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
        private val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)

        /** The playable file this row describes, or null when it is not one. */
        fun read(cursor: Cursor, collection: Uri): ScanCandidate? {
            val path = pathOf(cursor) ?: return null
            val name = nameOf(cursor, path)
            return if (ScanPlanner.isPlayable(name)) {
                candidate(cursor, collection, path, name)
            } else {
                null
            }
        }

        private fun candidate(
            cursor: Cursor,
            collection: Uri,
            path: String,
            name: String,
        ): ScanCandidate = ScanCandidate(
            path = path,
            uri = ContentUris.withAppendedId(collection, cursor.getLong(idIdx)).toString(),
            displayName = name,
            size = cursor.getLong(sizeIdx),
            // MediaStore reports seconds; normalise to millis.
            lastModified = cursor.getLong(modIdx) * 1000L,
            durationMs = durationOf(cursor),
            title = cursor.getStringOrNull(titleIdx),
            artist = cursor.getStringOrNull(artistIdx)?.takeIf { it != "<unknown>" },
            album = cursor.getStringOrNull(albumIdx)?.takeIf { it != "<unknown>" },
            mimeType = cursor.getStringOrNull(mimeIdx),
            isVideo = ScanPlanner.isVideo(name),
        )

        /**
         * The name of the file.
         *
         * The display name is not always on offer - the downloads collection
         * refuses the column - and the file name is right in any case.
         */
        private fun nameOf(cursor: Cursor, path: String): String =
            cursor.getStringOrNull(nameIdx)?.takeIf { it.isNotBlank() } ?: File(path).name

        /** The path of the file, either given directly or built from the folder. */
        private fun pathOf(cursor: Cursor): String? {
            val dataPath = dataIdx.takeIf { it >= 0 }?.let { cursor.getStringOrNull(it) }
            val relative = cursor.getStringOrNull(relIdx)
            val fileName = cursor.getStringOrNull(titleIdx)
            val built = if (relative != null && !fileName.isNullOrBlank()) {
                File(VOLUME_ROOT, relative + fileName).absolutePath
            } else {
                null
            }
            return dataPath ?: built
        }

        private fun durationOf(cursor: Cursor): Long =
            if (durIdx >= 0 && !cursor.isNull(durIdx)) cursor.getLong(durIdx) else 0L
    }

    private companion object {
        const val TAG = "LibraryScanner"

        /** The user volume the relative paths of the downloads rows point into. */
        const val VOLUME_ROOT = "/storage/emulated/0"
    }
}

internal fun Cursor.getStringOrNull(index: Int): String? =
    if (index >= 0 && !isNull(index)) getString(index) else null
