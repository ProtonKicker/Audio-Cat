package com.audiocat.ui.songs

import com.audiocat.ui.files.FileRow

/**
 * Chip filters for the song list.
 *
 * These labels have no matching string resources, and the list is small enough
 * for in-memory filtering.
 */
enum class SongFilter(val label: String) {
    ALL("All"),
    LISTED("Listed"),
    UNLISTED("Unlisted"),
    AUDIO("Audio"),
    VIDEO("Video"),
    ;

    /** True when [row] survives this filter. */
    fun matches(row: FileRow): Boolean = when (this) {
        ALL -> true
        LISTED -> !row.track.unlisted
        UNLISTED -> row.track.unlisted
        AUDIO -> !row.track.isVideo
        VIDEO -> row.track.isVideo
    }
}
