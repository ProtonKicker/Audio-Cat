package com.audiocat.ui.songs

import com.audiocat.data.db.Track
import com.audiocat.data.db.TrackSort

/** Sorts a track list the way the default-sort setting says. */
internal fun List<Track>.sortedFor(sort: TrackSort): List<Track> = when (sort) {
    TrackSort.DATE_ADDED_DESC -> sortedByDescending { it.dateAdded }
    TrackSort.TITLE_ASC -> sortedBy { it.title.lowercase() }
    TrackSort.ARTIST_ASC -> sortedWith(
        compareBy({ it.artist?.lowercase() ?: NO_ARTIST }, { it.title.lowercase() }),
    )
    TrackSort.DURATION_DESC -> sortedByDescending { it.durationMs }
    TrackSort.SIZE_DESC -> sortedByDescending { it.fileSize }
}

/** Sorts a track without an artist to the end of the list. */
private const val NO_ARTIST = "\uFFFF"
