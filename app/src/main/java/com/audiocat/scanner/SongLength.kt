package com.audiocat.scanner

/**
 * What counts as a song.
 *
 * A clip of a few seconds is a notification, a stray recording or a fragment
 * of something else - not music, and no reason to swipe past it in the queue.
 * The user's threshold decides. A file the platform never measured keeps its
 * place: a length of zero is an absence, not a verdict.
 */
object SongLength {

    /** True when a file of [durationMs] is long enough to be a song. */
    fun isLongEnough(durationMs: Long, minDurationMs: Long): Boolean =
        minDurationMs <= 0L || durationMs <= 0L || durationMs >= minDurationMs
}
