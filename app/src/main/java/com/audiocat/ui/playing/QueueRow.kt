package com.audiocat.ui.playing

import com.audiocat.data.db.Track

/**
 * One row of the queue: the song, and whether it is the song that plays.
 *
 * The mark belongs to the row rather than to the list, because the row is what
 * the list draws: when the next song starts, the row that was playing and the
 * row that now plays are two different rows, and only the rows can say so.
 */
data class QueueRow(val track: Track, val playing: Boolean)
