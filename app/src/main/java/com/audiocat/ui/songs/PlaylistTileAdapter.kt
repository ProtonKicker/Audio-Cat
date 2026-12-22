package com.audiocat.ui.songs

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.audiocat.R
import com.audiocat.data.db.Playlist
import com.audiocat.databinding.ItemSongTileBinding

/** A playlist as it appears inside the "Your playlists" folder. */
data class PlaylistTile(val playlist: Playlist, val trackCount: Int)

/**
 * The playlist rows of the folder group on the Songs home screen.
 *
 * A tap opens the playlist, the corner button plays it without opening it, and
 * a long press asks what to do with it - the three gestures the home screen
 * offers.
 */
class PlaylistTileAdapter(
    private val onOpen: (Playlist) -> Unit,
    private val onPlay: (Playlist) -> Unit,
    private val onMenu: (Playlist) -> Unit,
) : ListAdapter<PlaylistTile, PlaylistTileAdapter.TileHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileHolder =
        TileHolder(ItemSongTileBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: TileHolder, position: Int) =
        holder.bind(getItem(position))

    inner class TileHolder(
        private val binding: ItemSongTileBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.tileRoot.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onOpen(getItem(position).playlist)
            }
            binding.tilePlay.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onPlay(getItem(position).playlist)
            }
            binding.tileRoot.setOnLongClickListener {
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) {
                    false
                } else {
                    onMenu(getItem(position).playlist)
                    true
                }
            }
        }

        fun bind(tile: PlaylistTile) {
            val context = binding.root.context
            binding.tileTitle.text = tile.playlist.name
            binding.tileCount.text = context.resources.getQuantityString(
                R.plurals.playlist_track_count,
                tile.trackCount,
                tile.trackCount,
            )
            // An empty playlist has nothing to play, so its corner button is
            // disabled rather than starting an empty queue.
            binding.tilePlay.isEnabled = tile.trackCount > 0
            binding.tilePlay.alpha = if (tile.trackCount > 0) 1f else DISABLED_ALPHA
        }
    }

    private companion object {
        /** How dim a disabled control reads. */
        const val DISABLED_ALPHA = 0.38f

        val DIFF = object : DiffUtil.ItemCallback<PlaylistTile>() {
            override fun areItemsTheSame(oldItem: PlaylistTile, newItem: PlaylistTile): Boolean =
                oldItem.playlist.id == newItem.playlist.id

            override fun areContentsTheSame(oldItem: PlaylistTile, newItem: PlaylistTile): Boolean =
                oldItem == newItem
        }
    }
}
