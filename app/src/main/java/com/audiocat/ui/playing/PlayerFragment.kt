package com.audiocat.ui.playing

import android.os.Bundle
import android.view.View
import androidx.annotation.OptIn as AndroidXOptIn
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.audiocat.AudioCatApp
import com.audiocat.MainActivity
import com.audiocat.R
import com.audiocat.data.RepeatMode
import com.audiocat.databinding.FragmentNowPlayingBinding
import com.audiocat.playback.PlaybackErrors
import com.audiocat.playback.PlayerConnection
import com.audiocat.ui.common.ArtworkLoader
import com.audiocat.ui.common.Formatters
import com.audiocat.ui.common.SpeedPicker
import com.audiocat.ui.common.settleUpdates
import com.google.android.material.color.MaterialColors
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Player tab: what is playing, the queue of the list it came from, and the
 * transport.
 *
 * The big cover that used to fill this page is gone. Its place is taken by the
 * queue of the list that is playing - the songs are visible, can be tapped to
 * jump, and can be reordered, which is what a player is actually used for
 * while something is playing.
 */
@AndroidXOptIn(UnstableApi::class)
class PlayerFragment : Fragment(R.layout.fragment_now_playing) {

    private var binding: FragmentNowPlayingBinding? = null

    /** The queue of the list that is playing. */
    private var queueAdapter: QueueAdapter? = null

    private val player: PlayerConnection
        get() = (requireActivity() as MainActivity).player

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = FragmentNowPlayingBinding.bind(view).also { this.binding = it }

        binding.bigPlayPause.setOnClickListener { player.playPause() }
        binding.bigNext.setOnClickListener { player.next() }
        binding.bigPrevious.setOnClickListener { player.previous() }
        binding.bigShuffle.setOnClickListener { player.setShuffle(!player.shuffle.value) }
        binding.bigRepeat.setOnClickListener { player.cycleRepeat() }
        binding.btnSpeed.setOnClickListener { SpeedPicker.show(requireContext()) }
        // Putting the song that plays into a list is something a user does
        // while the song is playing, so the button belongs on this page.
        binding.btnAddToPlaylist.setOnClickListener {
            val path = player.currentTrack.value?.path ?: return@setOnClickListener
            PlaylistPickerDialog.newInstance(listOf(path))
                .show(parentFragmentManager, PlaylistPickerDialog.TAG)
        }
        // Tapping the cover opens the cover sheet for whatever is playing: that
        // is where a user looks when they want to change the picture.
        binding.bigArt.setOnClickListener {
            val path = player.currentTrack.value?.path ?: return@setOnClickListener
            CoverSheet.newInstance(path).show(parentFragmentManager, CoverSheet.TAG)
        }

        setUpQueue(binding)
        binding.bigSeek.setOnSeekBarChangeListener(
            object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val duration = player.durationMs.value
                    if (duration > 0) {
                        binding.bigPosition.text = Formatters.duration(duration * value / 1000)
                    }
                }

                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar) = Unit

                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar) {
                    player.seekToFraction(seekBar.progress / 1000f)
                }
            },
        )
        observe(binding)
        observeQueue(binding)
    }

    /** The queue list under the transport header. */
    private fun setUpQueue(binding: FragmentNowPlayingBinding) {
        val adapter = QueueAdapter(
            onClick = { position -> player.jumpToQueuePosition(position) },
            onRemove = { position -> player.removeFromQueue(position) },
        )
        queueAdapter = adapter
        // The queue reads from the bottom up: the songs sit in the reach of
        // the thumb, and a queue with few songs leaves the empty space at the
        // top instead of floating away from the hand.
        binding.playerQueueList.layoutManager = LinearLayoutManager(requireContext()).apply {
            reverseLayout = true
        }
        // The queue repaints the rows that changed and leaves the rest
        // alone, so the list never cross-fades under the finger.
        binding.playerQueueList.settleUpdates()
        binding.playerQueueList.adapter = adapter
        attachDragToReorder(binding.playerQueueList, adapter)
    }

    /**
     * Enables drag-to-reorder on the queue.
     *
     * The drag starts from the row's handle, so scrolling the list keeps
     * working the way the user expects.
     */
    private fun attachDragToReorder(list: RecyclerView, adapter: QueueAdapter) {
        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            0,
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder,
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                adapter.moveLocally(from, to)
                player.moveInQueue(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun isLongPressDragEnabled(): Boolean = false

            override fun onSelectedChanged(
                viewHolder: RecyclerView.ViewHolder?,
                actionState: Int,
            ) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    adapter.isDragging = true
                }
            }

            override fun clearView(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
            ) {
                super.clearView(recyclerView, viewHolder)
                adapter.isDragging = false
            }
        }
        val helper = ItemTouchHelper(callback)
        helper.attachToRecyclerView(list)
        adapter.onStartDrag = { holder -> helper.startDrag(holder) }
    }

    private fun observe(binding: FragmentNowPlayingBinding) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(player.currentTrack, player.isPlaying) { track, playing -> track to playing }
                        .collect { (track, playing) ->
                            binding.bigTitle.text = track?.title ?: getString(R.string.now_playing_nothing)
                            binding.bigArtist.text = track?.artist
                                ?: getString(R.string.now_playing_unknown_artist)
                            binding.bigPlayPause.setImageResource(
                                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                            )
                            ArtworkLoader.load(binding.bigArt, track?.artPath)
                        }
                }
                launch {
                    combine(player.positionMs, player.durationMs, ::Pair)
                        .collect { (position, duration) ->
                            binding.bigPosition.text = Formatters.duration(position)
                            binding.bigDuration.text = Formatters.duration(duration)
                            if (duration > 0 && !binding.bigSeek.isPressed) {
                                binding.bigSeek.progress = (position * 1000 / duration).toInt()
                                    .coerceIn(0, 1000)
                            }
                        }
                }
                launch {
                    player.shuffle.collect { active ->
                        binding.bigShuffle.setColorFilter(accentOrMuted(binding, active))
                    }
                }
                launch {
                    player.repeat.collect { mode ->
                        binding.bigRepeat.apply {
                            setImageResource(
                                if (mode == RepeatMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                            )
                            setColorFilter(accentOrMuted(binding, mode != RepeatMode.OFF))
                        }
                    }
                }
                launch {
                    AudioCatApp.get().settings.settings
                        .collect { binding.btnSpeed.text = SpeedPicker.format(it.playbackSpeed) }
                }
                launch {
                    PlaybackErrors.messages.collect { message ->
                        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /** The queue of the list that is playing, and the name of that list. */
    private fun observeQueue(binding: FragmentNowPlayingBinding) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    player.queue.collect { queue ->
                        val items = queue.orderedTracks
                        queueAdapter?.submit(items, queue.cursor)
                        binding.playerQueueEmpty.isVisible = items.isEmpty()
                        binding.queueCount.text = resources.getQuantityString(
                            R.plurals.playlist_track_count,
                            items.size,
                            items.size,
                        )
                    }
                }
            }
        }
    }

    /** The accent colour, or the muted one when the control is off. */
    private fun accentOrMuted(binding: FragmentNowPlayingBinding, active: Boolean): Int =
        MaterialColors.getColor(
            binding.root,
            if (active) {
                com.google.android.material.R.attr.colorPrimary
            } else {
                com.google.android.material.R.attr.colorOnSurfaceVariant
            },
        )

    override fun onDestroyView() {
        binding?.playerQueueList?.adapter = null
        queueAdapter = null
        binding = null
        super.onDestroyView()
    }
}
