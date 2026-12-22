package com.audiocat.scanner

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.FileNotFoundException

/**
 * Whether the app can really get at a file.
 *
 * The media store lists rows the app may not read: a device's factory media,
 * and downloads that belong to another app. Stat-ing the path says no to both
 * - and says no to a file that is there but hidden from the app - so the
 * content uri is the better witness.
 */
object MediaAccess {

    private const val TAG = "LibraryScanner"

    /** True when the file behind [uri] can be opened for reading. */
    fun canOpen(context: Context, uri: String): Boolean = try {
        context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false
    } catch (error: FileNotFoundException) {
        Log.d(TAG, "no file behind $uri", error)
        false
    } catch (error: SecurityException) {
        Log.d(TAG, "no access to $uri", error)
        false
    }
}
