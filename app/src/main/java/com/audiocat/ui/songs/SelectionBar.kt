package com.audiocat.ui.songs

import androidx.core.view.isVisible
import com.audiocat.R
import com.audiocat.databinding.FragmentSongDetailBinding

/**
 * The action bar that slides in while rows are selected.
 *
 * It owns the selection itself: the list only has to ask which paths are
 * selected and mirror them into the rows. Every destructive action lives here
 * and asks for confirmation before it runs.
 */
class SelectionBar(private val binding: FragmentSongDetailBinding) {

    /** The paths of the selected rows. */
    private val selected = linkedSetOf<String>()

    /** True while the bar is showing. */
    var active = false
        private set

    /** Called whenever the selection changed, so the rows can repaint. */
    var onChanged: (() -> Unit)? = null

    /**
     * Wires the buttons.
     *
     * @param onRelist puts the selected tracks back into the visible library.
     * @param onUnlist hides the selected tracks from the visible library.
     * @param onAddToPlaylist adds the selected tracks to a playlist.
     * @param onBatchRename renames the selected tracks in one go.
     * @param onDelete removes the selected tracks from the device.
     */
    fun bind(
        onRelist: () -> Unit,
        onUnlist: () -> Unit,
        onAddToPlaylist: () -> Unit,
        onBatchRename: () -> Unit,
        onDelete: () -> Unit,
    ) {
        binding.btnSelectionClose.setOnClickListener { clear() }
        binding.btnRelist.setOnClickListener { onRelist() }
        binding.btnUnlist.setOnClickListener { onUnlist() }
        binding.btnAddToPlaylist.setOnClickListener { onAddToPlaylist() }
        binding.btnBatchRename.setOnClickListener { onBatchRename() }
        binding.btnDelete.setOnClickListener { onDelete() }
    }

    /**
     * Selects [path], or drops it when it was selected.
     *
     * The first long press starts the selection; the last one standing ends
     * it, so the bar never lingers with nothing selected.
     */
    fun toggle(path: String) {
        if (!active) {
            active = true
            selected.clear()
        }
        if (!selected.remove(path)) selected.add(path)
        if (selected.isEmpty()) {
            hide()
        } else {
            show(selected.size)
        }
        onChanged?.invoke()
    }

    /** Leaves the selection mode. */
    fun clear() {
        selected.clear()
        hide()
        onChanged?.invoke()
    }

    /** The selected paths. */
    fun paths(): Set<String> = selected

    /** True when [path] is selected. */
    fun isSelected(path: String): Boolean = path in selected

    /** Shows the bar with the number of selected tracks. */
    fun show(count: Int) {
        binding.selectionBar.isVisible = true
        binding.selectionCount.text = binding.root.context.getString(R.string.files_selected, count)
    }

    /** Hides the bar. */
    fun hide() {
        binding.selectionBar.isVisible = false
    }
}
