package com.audiocat.ui.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import com.audiocat.AudioCatApp
import com.audiocat.R
import java.io.File

/**
 * Resolves cached artwork to a loadable [Uri], and paints image views with it.
 *
 * Centralised so every screen shows the same placeholder behaviour and no screen
 * has to know how the cache is laid out.
 */
object ArtworkLoader {

    /**
     * The covers that are on screen, keyed by file and modification time.
     *
     * A cover is asked for again every time its row is rebound - the queue
     * changed, the selection started, the list was filtered - and reading the
     * file again on the main thread is what makes a list twitch while it
     * settles. The modification time is part of the key because a cover the
     * user replaced keeps its name.
     */
    private val covers = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** @return a file uri for the cached image, or null when there is none. */
    fun uri(artPath: String?): Uri? =
        AudioCatApp.get().artwork.fileByName(artPath)?.let(Uri::fromFile)

    /**
     * Paints [view] with the cover for [artPath], or with the default plate.
     *
     * Branching on the resolved file rather than on the column matters: a row can
     * remember a thumbnail that the cache no longer holds, and setting a null uri
     * leaves the view empty with nothing to show in its place.
     */
    fun load(view: ImageView, artPath: String?) {
        val file = AudioCatApp.get().artwork.fileByName(artPath)
        val bitmap = file?.let { cover(it) }
        if (bitmap != null) {
            view.setImageBitmap(bitmap)
        } else {
            view.setImageResource(R.drawable.art_default)
        }
    }

    /** The cover of a file, read once and kept. */
    private fun cover(file: File): Bitmap? {
        val key = "${file.name}@${file.lastModified()}"
        return covers.get(key) ?: decode(file)?.also { covers.put(key, it) }
    }

    /** Reads the cover, scaled down to what the app actually shows. */
    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    /**
     * How much to shrink the stored cover.
     *
     * The stored cover is larger than any view that shows it, so it is read at
     * the size the screen needs rather than at the size it was saved.
     */
    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= TARGET_PX) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    /** The longest edge a cover is read at. */
    private const val TARGET_PX = 320

    /** How much memory the decoded covers may take. */
    private const val CACHE_BYTES = 12 * 1024 * 1024
}
