package com.audiocat.ui.songs

import android.content.DialogInterface
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.audiocat.AudioCatApp
import com.audiocat.R
import com.audiocat.data.db.Playlist
import com.audiocat.databinding.DialogTextInputBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/**
 * The dialogs that create, rename and delete playlists.
 *
 * They live here because both the home screen and the playlist picker need
 * them, and a playlist is the one thing a user creates by name.
 */
object PlaylistEditor {

    /** Asks for a name and creates the playlist with it. */
    fun promptCreate(fragment: Fragment, onCreated: (Playlist) -> Unit = {}) {
        nameDialog(
            fragment = fragment,
            titleRes = R.string.playlist_new,
            positiveRes = R.string.playlist_create,
            initial = "",
        ) { name ->
            fragment.lifecycleScope.launch {
                val id = AudioCatApp.get().database.playlistDao().insert(Playlist(name = name))
                onCreated(Playlist(id = id, name = name))
            }
        }
    }

    /** Asks for a new name for [playlist] and stores it. */
    fun promptRename(fragment: Fragment, playlist: Playlist) {
        nameDialog(
            fragment = fragment,
            titleRes = R.string.playlist_rename,
            positiveRes = R.string.playlist_rename,
            initial = playlist.name,
        ) { name ->
            fragment.lifecycleScope.launch {
                AudioCatApp.get().database.playlistDao().rename(playlist.id, name)
            }
        }
    }

    /**
     * Asks what to do with a playlist.
     *
     * A long press offers the two things that can be done to one: rename it
     * or delete it.
     */
    fun promptActions(fragment: Fragment, playlist: Playlist) {
        val labels = arrayOf(
            fragment.getString(R.string.playlist_rename),
            fragment.getString(R.string.action_delete),
        )
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(playlist.name)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> promptRename(fragment, playlist)
                    else -> confirmDelete(fragment, playlist)
                }
            }
            .show()
    }

    /** Asks whether [playlist] should really be deleted. */
    fun confirmDelete(fragment: Fragment, playlist: Playlist) {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.playlist_delete)
            .setMessage(fragment.getString(R.string.playlist_delete_confirm, playlist.name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                fragment.lifecycleScope.launch {
                    AudioCatApp.get().database.playlistDao().delete(playlist.id)
                }
            }
            .show()
    }

    /** The shared name prompt behind create and rename. */
    private fun nameDialog(
        fragment: Fragment,
        titleRes: Int,
        positiveRes: Int,
        initial: String,
        onName: (String) -> Unit,
    ) {
        val dialogBinding = DialogTextInputBinding.inflate(fragment.layoutInflater)
        dialogBinding.inputLayout.hint = fragment.getString(R.string.playlist_name)
        dialogBinding.inputName.setText(initial)
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(titleRes)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(positiveRes) { _: DialogInterface, _: Int ->
                val name = dialogBinding.inputName.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) onName(name)
            }
            .show()
    }
}
