package com.audiocat.ui.songs

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.audiocat.AudioCatApp
import com.audiocat.R
import com.audiocat.data.db.Track
import com.audiocat.files.RenamePattern
import com.audiocat.files.RenamePlanner
import com.audiocat.files.RenameTarget
import com.audiocat.ui.files.RenameRunner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/**
 * The operations that change files on the device.
 *
 * They are shared by every screen that lists songs, so a rename always behaves
 * the same way - the extension is kept and the consent prompt is handled by
 * the runner the caller owns.
 */
object FileOps {

    /** Asks for a new name for [track] and renames it. */
    internal fun rename(fragment: Fragment, track: Track, renamer: RenameRunner) {
        FileTasks.promptRename(fragment, track) { name -> applyRename(fragment, track, name, renamer) }
    }

    /** Asks whether [track] should really be removed from the device. */
    fun confirmDelete(fragment: Fragment, track: Track) {
        FileTasks.confirmDelete(fragment, track) { delete(fragment, listOf(track)) }
    }

    /** Asks whether [tracks] should really be removed from the device. */
    fun confirmDeleteMany(fragment: Fragment, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val message = if (tracks.size == 1) {
            fragment.getString(R.string.files_delete_confirm_single, tracks.first().title)
        } else {
            fragment.getString(R.string.files_delete_confirm, tracks.size)
        }
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.files_delete)
            .setMessage(message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ -> delete(fragment, tracks) }
            .show()
    }

    /** Renames the file, keeping its extension. */
    private fun applyRename(
        fragment: Fragment,
        track: Track,
        newName: String,
        renamer: RenameRunner,
    ) {
        val extension = track.path.substringAfterLast('.', "")
        val stem = if (extension.isEmpty()) newName else newName.removeSuffix(".$extension")
        val plan = RenamePlanner.plan(
            listOf(RenameTarget(path = track.path, title = stem, artist = null)),
            RenamePattern(useTags = true),
        )
        fragment.lifecycleScope.launch {
            val app = AudioCatApp.get()
            val error = RenamePlanner.validate(
                plan,
                app.fileOperations.existingPathsFor(listOf(track.path)),
            )
            if (error != null) {
                snack(fragment, error)
            } else {
                renamer.apply(plan)
            }
        }
    }

    /** Removes the files from the device. */
    private fun delete(fragment: Fragment, tracks: List<Track>) {
        val paths = tracks.map { it.path }
        fragment.lifecycleScope.launch {
            val outcome = AudioCatApp.get().fileOperations.deleteFiles(paths)
            val message = if (outcome.failures.isEmpty()) {
                fragment.getString(R.string.files_deleted, outcome.renamed)
            } else {
                fragment.getString(R.string.files_delete_failed, outcome.failures.size)
            }
            snack(fragment, message)
        }
    }

    /** Shows [message] without a string resource of its own. */
    private fun snack(fragment: Fragment, message: String) {
        Snackbar.make(fragment.requireView(), message, Snackbar.LENGTH_LONG).show()
    }
}
