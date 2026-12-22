package com.audiocat.playback

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * What could not be played, said out loud.
 *
 * A file the device cannot decode is a normal thing to run into - a format the
 * hardware has no decoder for, or a container that is still encrypted. The
 * player used to skip such a file silently, which left the user staring at a
 * queue that skipped songs for no visible reason. These messages give the
 * screen something to show.
 */
object PlaybackErrors {

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** The messages, in the order they were reported. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** Reports a track that could not be played. */
    fun report(message: String) {
        _messages.tryEmit(message)
    }
}
