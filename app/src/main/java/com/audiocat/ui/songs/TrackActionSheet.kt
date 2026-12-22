package com.audiocat.ui.songs

import androidx.fragment.app.Fragment
import com.audiocat.MainActivity
import com.audiocat.R
import com.audiocat.data.db.Track
import com.audiocat.ui.playing.PlaylistPickerDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The action menu of a single song.
 *
 * Every list in the app offers the same actions on a song, so the menu is
 * built in one place. A host screen can add actions of its own - the song
 * detail adds "remove from playlist" - through [extra].
 */
class TrackActionSheet(
    private val fragment: Fragment,
    private val onRename: (Track) -> Unit,
    private val onDelete: (Track) -> Unit,
    private val onRemoveFromPlaylist: ((Track) -> Unit)? = null,
) {

    /** Shows the menu for [track]. */
    fun show(track: Track) {
        val context = fragment.requireContext()
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions += context.getString(R.string.action_play_next) to {
            player().playNext(listOf(track))
        }
        actions += context.getString(R.string.files_add_playlist) to {
            PlaylistPickerDialog.newInstance(listOf(track.path))
                .show(fragment.parentFragmentManager, PlaylistPickerDialog.TAG)
        }
        actions += context.getString(R.string.files_info) to {
            FileTasks.showInfo(fragment, track)
        }
        actions += context.getString(R.string.files_rename) to {
            onRename(track)
        }
        actions += context.getString(
            if (track.unlisted) R.string.files_relist else R.string.files_unlist,
        ) to {
            FileTasks.setUnlisted(fragment, listOf(track.path), !track.unlisted)
        }
        actions += context.getString(R.string.action_open_files) to {
            FileTasks.openInFiles(fragment, track)
        }
        actions += context.getString(R.string.files_delete) to {
            onDelete(track)
        }
        onRemoveFromPlaylist?.let { remove ->
            actions += context.getString(R.string.playlist_remove_from) to {
                remove(track)
            }
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(track.title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which ->
                actions[which].second()
            }
            .show()
    }

    private fun player() = (fragment.requireActivity() as MainActivity).player
}
