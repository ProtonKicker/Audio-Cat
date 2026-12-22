package com.audiocat.ui.songs

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.audiocat.AudioCatApp
import com.audiocat.R
import com.audiocat.data.db.Track
import com.audiocat.databinding.DialogTextInputBinding
import com.audiocat.files.FileManagerLauncher
import com.audiocat.ui.common.Formatters
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/**
 * The file level actions a song can be given.
 *
 * The same set is offered everywhere a song is listed, so the behaviour of
 * "rename" or "delete from device" never depends on the screen.
 */
object FileTasks {

    /** Bit rates are stored in bits per second. */
    private const val BITS_PER_KILOBIT = 1000

    /** Shows everything the app knows about [track]. */
    fun showInfo(fragment: Fragment, track: Track) {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.files_info)
            .setMessage(infoText(fragment, track))
            .setPositiveButton(R.string.action_ok, null)
            .show()
    }

    /** Asks for a new name for [track]. */
    fun promptRename(fragment: Fragment, track: Track, onRename: (String) -> Unit) {
        val dialogBinding = DialogTextInputBinding.inflate(fragment.layoutInflater)
        dialogBinding.inputLayout.hint = fragment.getString(R.string.files_file_name)
        dialogBinding.inputName.setText(track.displayTitle)
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.files_rename)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_ok) { _, _ ->
                val name = dialogBinding.inputName.text?.toString()?.trim().orEmpty()
                if (name.isNotEmpty()) onRename(name)
            }
            .show()
    }

    /** Hides the given tracks from, or puts them back into, the visible library. */
    fun setUnlisted(fragment: Fragment, paths: List<String>, unlisted: Boolean) {
        if (paths.isEmpty()) return
        fragment.lifecycleScope.launch {
            AudioCatApp.get().database.trackDao().setUnlisted(paths, unlisted)
        }
    }

    /** Shows a short message. */
    fun snack(fragment: Fragment, message: String) {
        Snackbar.make(fragment.requireView(), message, Snackbar.LENGTH_SHORT).show()
    }

    /**
     * Opens [track] in the device's file manager.
     *
     * The folder is tried first: that is where a user goes to move, share or
     * delete the file itself.
     */
    fun openInFiles(fragment: Fragment, track: Track) {
        val folder = track.folder ?: track.path.substringBeforeLast('/', "")
        val opened = FileManagerLauncher.openFolder(fragment.requireContext(), folder) ||
            FileManagerLauncher.openTrack(fragment.requireContext(), track)
        if (!opened) {
            Snackbar.make(fragment.requireView(), R.string.files_open_failed, Snackbar.LENGTH_SHORT)
                .show()
        }
    }

    /** Asks whether [track] should really be removed from the device. */
    fun confirmDelete(fragment: Fragment, track: Track, onDelete: () -> Unit) {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(R.string.files_delete)
            .setMessage(fragment.getString(R.string.files_delete_confirm_single, track.title))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ -> onDelete() }
            .show()
    }

    /** The readable summary shown by [showInfo]. */
    private fun infoText(fragment: Fragment, track: Track): String {
        val context = fragment.requireContext()
        return buildString {
            appendLine(track.path)
            appendLine(Formatters.fileSize(track.fileSize) + " · " + Formatters.duration(track.durationMs))
            track.mimeType?.let { appendLine(it) }
            if (track.sampleRate > 0) appendLine(track.sampleRate.toString() + " Hz")
            if (track.bitRate > 0) {
                appendLine((track.bitRate / BITS_PER_KILOBIT).toString() + " kbps")
            }
            if (track.channelCount > 0) appendLine(track.channelCount.toString() + " channels")
            appendLine(context.getString(R.string.files_folder, track.folder ?: "—"))
        }
    }
}
