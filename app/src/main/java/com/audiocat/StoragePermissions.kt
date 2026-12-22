package com.audiocat

import android.Manifest
import android.os.Build

/**
 * The media read permissions this app needs, for the running platform.
 *
 * Android 13 replaced READ_EXTERNAL_STORAGE with per-type grants, and the
 * video grant is needed separately because the library includes video
 * containers.
 */
internal fun requiredMediaPermissions(): List<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.READ_MEDIA_AUDIO)
        add(Manifest.permission.READ_MEDIA_VIDEO)
        // Cover art that sits next to the files, not inside them.
        add(Manifest.permission.READ_MEDIA_IMAGES)
        // Without this the playback notification is silently dropped on
        // stock Android 13+, which takes the notification, the lockscreen
        // transport and the media buttons with it. OEM builds (HyperOS)
        // let a media session post anyway, so this only shows up on Pixel.
        add(Manifest.permission.POST_NOTIFICATIONS)
    } else {
        add(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}
