package com.audiocat.ui.playing

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.audiocat.R
import com.audiocat.data.db.Track
import com.audiocat.databinding.ItemQueueBinding
import com.audiocat.ui.common.ArtworkLoader
import com.audiocat.ui.common.Formatters
import com.audiocat.ui.common.diffRows
import com.audiocat.ui.common.tweenTextColor
import com.google.android.material.color.MaterialColors

/**
 * Queue rows with a drag handle.
 *
 * A plain [RecyclerView.Adapter] is used rather than a ListAdapter because the
 * queue is short and drag-and-drop needs stable positions more than diffing.
 *
 * The rows are updated by diff, never wholesale: the service echoes the whole
 * queue whenever the song changes, and redrawing every row for that is what
 * made the queue flicker while it was playing.
 */
class QueueAdapter(
    private val onClick: (position: Int) -> Unit,
    private val onRemove: (position: Int) -> Unit,
) : RecyclerView.Adapter<QueueAdapter.QueueViewHolder>() {

    private val items = mutableListOf<QueueRow>()

    /** True while the user drags a row. */
    private var dragging = false

    /** The queue that arrived while a row was being dragged. */
    private var pending: Pair<List<Track>, Int>? = null

    /** Invoked when the user presses a row's drag handle. */
    var onStartDrag: ((RecyclerView.ViewHolder) -> Unit)? = null

    /**
     * True while the user is dragging a row.
     *
     * The service answers a move with the whole queue, and redrawing the list
     * under the finger would break the drag: the row would jump back and the
     * move would end after one step. The answer is therefore held back until
     * the drag is over.
     */
    var isDragging: Boolean
        get() = dragging
        set(value) {
            dragging = value
            if (!value) {
                pending?.let { (tracks, index) ->
                    pending = null
                    apply(tracks, index)
                }
            }
        }

    fun submit(tracks: List<Track>, playingIndex: Int) {
        if (dragging) {
            pending = tracks to playingIndex
            return
        }
        apply(tracks, playingIndex)
    }

    /**
     * Replaces the rows with [tracks], touching only the rows that changed.
     *
     * The rows that did not change are left alone: rebinding them would
     * decode their covers again and make the whole list twitch.
     */
    private fun apply(tracks: List<Track>, playingIndex: Int) {
        val next = tracks.mapIndexed { index, track -> QueueRow(track, index == playingIndex) }
        val previous = items.toList()
        if (previous == next) return
        val diff = diffRows(
            previous,
            next,
            sameRow = { old, new -> old.track.path == new.track.path },
        )
        items.clear()
        items.addAll(next)
        diff.dispatchUpdatesTo(this)
    }

    /**
     * Moves a row locally so the list follows the finger without waiting for the
     * service round-trip. The service emits the authoritative order afterwards.
     */
    fun moveLocally(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices) return
        val moved = items.removeAt(from)
        items.add(to, moved)
        notifyItemMoved(from, to)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QueueViewHolder =
        QueueViewHolder(ItemQueueBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: QueueViewHolder, position: Int) =
        holder.bind(items[position], repaintOnly = false)

    override fun onBindViewHolder(
        holder: QueueViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) = holder.bind(items[position], repaintOnly = payloads.isNotEmpty())

    inner class QueueViewHolder(
        private val binding: ItemQueueBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        /** What the row looked like when it was last drawn. */
        private var playing = false

        init {
            binding.queueRowRoot.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onClick(position)
            }
            binding.queueRemove.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onRemove(position)
            }
            binding.dragHandle.setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    onStartDrag?.invoke(this)
                }
                false
            }
        }

        /**
         * Draws the row.
         *
         * [repaintOnly] is set when the row did not change except for the mark
         * of the song that plays; then only that mark moves, and the title and
         * the cover are left where they are.
         */
        fun bind(row: QueueRow, repaintOnly: Boolean) {
            if (repaintOnly) {
                if (playing != row.playing) {
                    playing = row.playing
                    paintTitle(row.playing, moving = true)
                }
                return
            }
            val context = binding.root.context
            binding.queueTitle.text = row.track.title
            binding.queueSubtitle.text = buildString {
                append(row.track.artist ?: context.getString(R.string.now_playing_unknown_artist))
                if (row.track.durationMs > 0) {
                    append(" · ")
                    append(Formatters.duration(row.track.durationMs))
                }
            }
            ArtworkLoader.load(binding.queueArt, row.track.artPath)
            playing = row.playing
            paintTitle(row.playing, moving = false)
        }

        /**
         * Marks the song that plays.
         *
         * The song that plays is written in full ink, the songs that wait are
         * written in the softer ink: the eye finds the current song without a
         * badge, and the mark travels when the song changes.
         */
        private fun paintTitle(isPlaying: Boolean, moving: Boolean) {
            val target = MaterialColors.getColor(
                binding.queueTitle,
                if (isPlaying) {
                    com.google.android.material.R.attr.colorOnSurface
                } else {
                    com.google.android.material.R.attr.colorSecondary
                },
            )
            if (moving) {
                binding.queueTitle.tweenTextColor(target)
            } else {
                binding.queueTitle.setTextColor(target)
            }
        }
    }
}
