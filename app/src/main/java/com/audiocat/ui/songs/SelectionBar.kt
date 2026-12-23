package com.audiocat.ui.songs

import androidx.core.view.isVisible
import com.audiocat.R
import com.audiocat.databinding.FragmentSongDetailBinding
import com.audiocat.ui.common.Motion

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
     * Counts the movements of the bar.
     *
     * A bar that is on its way down must not take the bar down with it when
     * the user selects another row while it is still moving.
     */
    private var moveToken = 0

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
            leave()
        } else {
            show(selected.size)
        }
        onChanged?.invoke()
    }

    /** Leaves the selection mode. */
    fun clear() {
        selected.clear()
        leave()
        onChanged?.invoke()
    }

    /** The selected paths. */
    fun paths(): Set<String> = selected

    /** True when [path] is selected. */
    fun isSelected(path: String): Boolean = path in selected

    /**
     * Shows the bar with the number of selected tracks.
     *
     * The bar comes up from the edge instead of appearing out of nowhere: a
     * control that pops into place reads as a mistake.
     */
    fun show(count: Int) {
        val bar = binding.selectionBar
        binding.selectionCount.text = binding.root.context.getString(R.string.files_selected, count)
        moveToken += 1
        if (!bar.isVisible) {
            bar.isVisible = true
            bar.alpha = 0f
            bar.translationY = travel()
        }
        bar.animate().cancel()
        bar.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(Motion.SCREEN_IN_MS)
            .setInterpolator(Motion.SETTLE)
            .start()
    }

    /**
     * Ends the selection.
     *
     * The mode belongs to the selection: when the last row is unticked, the
     * rows go back to being plain rows and the bar goes away with them.
     * Leaving the mode on with nothing selected left the list showing tick
     * boxes that nothing could act on.
     */
    private fun leave() {
        active = false
        hide()
    }

    /** Takes the bar back down. */
    private fun hide() {
        val bar = binding.selectionBar
        if (!bar.isVisible) return
        val token = ++moveToken
        bar.animate().cancel()
        bar.animate()
            .alpha(0f)
            .translationY(travel())
            .setDuration(Motion.SCREEN_OUT_MS)
            .setInterpolator(Motion.SETTLE)
            .withEndAction {
                if (token != moveToken) return@withEndAction
                bar.isVisible = false
                bar.alpha = 1f
                bar.translationY = 0f
            }
            .start()
    }

    /** How far the bar travels when it moves. */
    private fun travel(): Float =
        TRAVEL_DP * binding.root.resources.displayMetrics.density

    private companion object {
        /** The travel of the bar, in dp. */
        const val TRAVEL_DP = 24f
    }
}
