package com.audiocat.ui.files

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.audiocat.R
import com.audiocat.databinding.ItemTrackBinding
import com.audiocat.ui.common.ArtworkLoader

/**
 * Renders [FileRow]s in the Files tab.
 *
 * Selection lives in the fragment (the single source of truth) and is mirrored
 * here through [render], so entering selection mode or ticking one row only
 * repaints the rows that are on screen.
 */
class FilesAdapter(
    private val onRowClick: (FileRow) -> Unit,
    private val onRowLongClick: (FileRow) -> Unit,
    private val onMoreClick: (FileRow) -> Unit,
) : ListAdapter<FileRow, FilesAdapter.RowHolder>(DIFF) {

    private var selectionMode = false
    private var selectedPaths: Set<String> = emptySet()

    /**
     * Mirrors the fragment's selection state into the visible rows.
     *
     * The rows are repainted, not rebound: rebinding would read every cover
     * again, which is what made the list flash when the selection started.
     */
    fun render(selectionMode: Boolean, selectedPaths: Set<String>) {
        if (this.selectionMode == selectionMode && this.selectedPaths == selectedPaths) return
        this.selectionMode = selectionMode
        // A copy, not the set itself. The caller hands over the live
        // selection, and comparing the live set with itself always says
        // "nothing changed" - so every row after the first one was left
        // unticked, and the list looked like the selection had not happened.
        this.selectedPaths = selectedPaths.toSet()
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder =
        RowHolder(ItemTrackBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: RowHolder, position: Int) =
        holder.bind(getItem(position))

    override fun onBindViewHolder(
        holder: RowHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.isEmpty()) {
            holder.bind(getItem(position))
        } else {
            holder.bindSelection(getItem(position))
        }
    }

    inner class RowHolder(private val binding: ItemTrackBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(row: FileRow) {
            binding.rowTitle.text = row.title
            binding.rowSubtitle.text = row.subtitle
            binding.rowDuration.text = row.duration
            binding.rowVideoBadge.isVisible = row.track.isVideo
            binding.rowUnlisted.isVisible = row.track.unlisted
            bindSelection(row)

            ArtworkLoader.load(binding.rowArt, row.track.artPath)

            binding.rowRoot.setOnClickListener { onRowClick(row) }
            binding.rowRoot.setOnLongClickListener {
                onRowLongClick(row)
                true
            }
            binding.rowMore.setOnClickListener { onMoreClick(row) }
        }

        /** Repaints only what the selection changes. */
        fun bindSelection(row: FileRow) {
            binding.rowCheck.isVisible = selectionMode
            binding.rowCheck.isChecked = row.path in selectedPaths
            // Inside selection mode a tap already toggles the row, so the
            // overflow menu would only get in the way.
            binding.rowMore.isVisible = !selectionMode
        }
    }

    private companion object {
        /** Marks a repaint that only touches the selection. */
        const val PAYLOAD_SELECTION = "selection"

        val DIFF = object : DiffUtil.ItemCallback<FileRow>() {
            override fun areItemsTheSame(oldItem: FileRow, newItem: FileRow): Boolean =
                oldItem.path == newItem.path

            override fun areContentsTheSame(oldItem: FileRow, newItem: FileRow): Boolean =
                oldItem == newItem
        }
    }
}
