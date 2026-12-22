package com.audiocat.ui.songs

import android.content.Context
import android.os.Bundle
import com.audiocat.R
import com.audiocat.data.db.AudioCatDatabase
import com.audiocat.data.db.Track

/**
 * How many songs the "Most played" and "Recent" lists show.
 *
 * A list of the whole library ordered by play count says little; the top of it
 * is what a user actually wants to see.
 */
const val MOST_PLAYED_LIMIT = 50

/**
 * The lists the Songs tab can open.
 *
 * The system lists are not playlists: they cannot be renamed or deleted,
 * which is exactly what separates them from the user's own lists.
 */
sealed class SongTarget {

    /** Every song on the device. */
    data object AllMusic : SongTarget()

    /** The songs that were played most often. */
    data object MostPlayed : SongTarget()

    /** The songs that were played last, newest first. */
    data object Recent : SongTarget()

    /** One of the user's own playlists. */
    data class Playlist(val id: Long, val name: String) : SongTarget()

    companion object {

        /** Key of the list kind in the fragment arguments. */
        const val ARG_KIND = "kind"

        /** Key of the playlist id in the fragment arguments. */
        const val ARG_ID = "playlist_id"

        /** Key of the playlist name in the fragment arguments. */
        const val ARG_NAME = "playlist_name"

        private const val KIND_ALL = "all"
        private const val KIND_MOST = "most"
        private const val KIND_RECENT = "recent"
        private const val KIND_PLAYLIST = "playlist"

        /** The arguments a list is opened with. */
        fun argumentsFor(target: SongTarget): Bundle = Bundle().apply {
            when (target) {
                SongTarget.AllMusic -> putString(ARG_KIND, KIND_ALL)
                SongTarget.MostPlayed -> putString(ARG_KIND, KIND_MOST)
                SongTarget.Recent -> putString(ARG_KIND, KIND_RECENT)
                is SongTarget.Playlist -> {
                    putString(ARG_KIND, KIND_PLAYLIST)
                    putLong(ARG_ID, target.id)
                    putString(ARG_NAME, target.name)
                }
            }
        }

        /** Reads a list back from the arguments of a screen. */
        fun fromArguments(bundle: Bundle?): SongTarget = when (bundle?.getString(ARG_KIND)) {
            KIND_ALL -> AllMusic
            KIND_MOST -> MostPlayed
            KIND_RECENT -> Recent
            else -> Playlist(
                id = bundle?.getLong(ARG_ID) ?: 0L,
                name = bundle?.getString(ARG_NAME).orEmpty(),
            )
        }
    }
}

/** The tracks of this list, in the order the list defines. */
suspend fun SongTarget.loadTracks(database: AudioCatDatabase): List<Track> = when (this) {
    SongTarget.AllMusic -> database.trackDao().visibleOnce()
    SongTarget.MostPlayed -> database.trackDao().mostPlayedOnce().take(MOST_PLAYED_LIMIT)
    SongTarget.Recent -> database.trackDao().recentlyPlayedOnce().take(MOST_PLAYED_LIMIT)
    is SongTarget.Playlist -> database.playlistTrackDao().tracksOnce(id)
}

/** The title of this list, used in the header and above the queue. */
fun SongTarget.title(context: Context): String = when (this) {
    SongTarget.AllMusic -> context.getString(R.string.songs_all_music)
    SongTarget.MostPlayed -> context.getString(R.string.songs_most_played)
    SongTarget.Recent -> context.getString(R.string.songs_recent)
    is SongTarget.Playlist -> this.name
}
