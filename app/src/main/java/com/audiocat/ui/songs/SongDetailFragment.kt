package com.audiocat.ui.songs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.audiocat.AudioCatApp
import com.audiocat.MainActivity
import com.audiocat.R
import com.audiocat.data.db.Track
import com.audiocat.data.db.TrackSort
import com.audiocat.databinding.FragmentSongDetailBinding
import com.audiocat.playback.PlaybackErrors
import com.audiocat.playback.PlayerConnection
import com.audiocat.ui.files.BatchRenameDialog
import com.audiocat.ui.files.FileRow
import com.audiocat.ui.files.FilesAdapter
import com.audiocat.ui.files.RenameRunner
import com.audiocat.ui.common.settleUpdates
import com.audiocat.ui.playing.PlaylistPickerDialog
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The songs of one list: the whole library, the most played songs, or one of
 * the user's own playlists.
 *
 * The rows are the library rows, so every file action the old Files tab
 * offered - rename, unlist, delete from the device, file info - is available
 * here as well, plus opening the file in the device's file manager.
 */
class SongDetailFragment : Fragment(R.layout.fragment_song_detail) {

    private var binding: FragmentSongDetailBinding? = null
    private var adapter: FilesAdapter? = null
    private var selectionBar: SelectionBar? = null
    private var actionSheet: TrackActionSheet? = null
    private var filterChips: FilterChips? = null

    /** The list this screen shows. */
    private val target: SongTarget by lazy { SongTarget.fromArguments(arguments) }

    /** Every track of the list, before the chip filter narrows it. */
    private var currentTracks: List<Track> = emptyList()

    /** The order the library list follows; a playlist keeps its own order. */
    private var sort: TrackSort = TrackSort.DATE_ADDED_DESC

    /** The rows the user can see right now. */
    private var visibleRows: List<FileRow> = emptyList()

    private val app get() = AudioCatApp.get()

    private val player: PlayerConnection
        get() = (requireActivity() as MainActivity).player

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        FragmentSongDetailBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = binding ?: return
        val renamer = RenameRunner(this, viewLifecycleOwner.lifecycleScope) { outcome ->
            when {
                outcome.failures.isNotEmpty() ->
                    FileTasks.snack(this, getString(R.string.rename_failed, outcome.failures.size))
                outcome.renamed > 0 ->
                    FileTasks.snack(this, getString(R.string.rename_applied, outcome.renamed))
            }
        }
        setUpChrome(binding)
        setUpList(binding, renamer)
        observeTracks()
    }

    /** The header, the chips and the open-in-files button. */
    private fun setUpChrome(binding: FragmentSongDetailBinding) {
        binding.detailTitle.text = target.title(requireContext())
        binding.btnBack.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.btnOpenFiles.setOnClickListener {
            val track = visibleRows.firstOrNull()?.track
            if (track == null) {
                FileTasks.snack(this, getString(R.string.songs_nothing_to_open))
            } else {
                FileTasks.openInFiles(this, track)
            }
        }
        // Only the whole library is narrowed by chips; a playlist is exactly
        // what the user put together.
        val chips = FilterChips(binding.filterLibrary, binding.filterKinds)
        filterChips = chips
        binding.filterScroll.isVisible = target is SongTarget.AllMusic
        // The library starts on the songs the user can see. The tracks they
        // unlisted are in the list too, but behind the "Unlisted" chip.
        val initial = if (target is SongTarget.AllMusic) SongFilter.LISTED else SongFilter.ALL
        chips.build(initial) { render(currentTracks, sort) }
    }

    /** The song list, the selection bar and the per-song actions. */
    private fun setUpList(binding: FragmentSongDetailBinding, renamer: RenameRunner) {
        val listAdapter = FilesAdapter(
            onRowClick = ::onRowClicked,
            onRowLongClick = { row -> selectionBar?.toggle(row.path) },
            onMoreClick = { row -> actionSheet?.show(row.track) },
        )
        adapter = listAdapter
        binding.detailList.layoutManager = LinearLayoutManager(requireContext())
        // The rows are repainted, never cross-faded: a list of songs that
        // blinks while it is being read is worse than one that does not move.
        binding.detailList.settleUpdates()
        binding.detailList.adapter = listAdapter

        val bar = SelectionBar(binding)
        selectionBar = bar
        bar.onChanged = { listAdapter.render(bar.active, bar.paths()) }
        bar.bind(
            onRelist = {
                val paths = bar.paths().toList()
                FileTasks.setUnlisted(this, paths, unlisted = false)
                // The tracks leave the list they were picked from, so the
                // selection ends with them.
                bar.clear()
            },
            onUnlist = {
                val paths = bar.paths().toList()
                FileTasks.setUnlisted(this, paths, unlisted = true)
                // The tracks leave the visible list, so the selection ends
                // with them instead of counting rows that are no longer there.
                bar.clear()
            },
            onAddToPlaylist = {
                PlaylistPickerDialog.newInstance(bar.paths().toList())
                    .show(requireActivity().supportFragmentManager, PlaylistPickerDialog.TAG)
            },
            onBatchRename = {
                BatchRenameDialog.newInstance(bar.paths().toList())
                    .show(requireActivity().supportFragmentManager, BatchRenameDialog.TAG)
            },
            onDelete = {
                val chosen = currentTracks.filter { it.path in bar.paths() }
                FileOps.confirmDeleteMany(this, chosen)
            },
        )

        actionSheet = TrackActionSheet(
            fragment = this,
            onRename = { track -> FileOps.rename(this, track, renamer) },
            onDelete = { track -> FileOps.confirmDelete(this, track) },
            // Only a playlist can lose a song; the other lists are not one.
            onRemoveFromPlaylist = if (target is SongTarget.Playlist) ::removeFromPlaylist else null,
        )
    }

    /** Follows the list and repaints the rows. */
    private fun observeTracks() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val current = target
                val flow = when (current) {
                    // Every track, not just the visible ones: the "Unlisted"
                    // chip needs the hidden tracks to be in the list, or a
                    // song the user unlisted could never be found again.
                    SongTarget.AllMusic -> app.database.trackDao().observeAll()
                    SongTarget.MostPlayed -> app.database.trackDao().observeMostPlayed()
                    SongTarget.Recent -> app.database.trackDao().observeRecentlyPlayed()
                    is SongTarget.Playlist ->
                        app.database.playlistTrackDao().observeTracks(current.id)
                }
                combine(flow, app.settings.settings) { tracks, settings ->
                    tracks to settings.defaultSort
                }.collect { (tracks, order) ->
                    sort = TrackSort.fromKey(order)
                    render(tracks, sort)
                }
                launch {
                    PlaybackErrors.messages.collect { message ->
                        val view = view ?: return@collect
                        Snackbar.make(view, message, Snackbar.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /**
     * Applies the chip filter and hands the rows to the list.
     *
     * The order follows the list: a playlist keeps the order the user put it
     * in, the most played list keeps the order of the play count, and the
     * whole library follows the sort order from Settings.
     */
    private fun render(tracks: List<Track>, sort: TrackSort) {
        currentTracks = when (target) {
            is SongTarget.Playlist -> tracks
            is SongTarget.MostPlayed -> tracks.take(MOST_PLAYED_LIMIT)
            is SongTarget.Recent -> tracks.take(MOST_PLAYED_LIMIT)
            else -> tracks.sortedFor(sort)
        }
        val active = filterChips?.active().orEmpty()
        // The most played list is a list of statistics, so its rows carry
        // the number of plays.
        val showPlays = target is SongTarget.MostPlayed
        val rows = currentTracks.map { track -> FileRow(track, showPlays) }
            .filter { row -> active.all { it.matches(row) } }
        visibleRows = rows
        adapter?.submitList(rows)
        binding?.detailEmpty?.isVisible = rows.isEmpty()
        binding?.detailSubtitle?.text = resources.getQuantityString(
            R.plurals.playlist_track_count,
            rows.size,
            rows.size,
        )
    }

    /** A tap plays the song - and with it the whole list it belongs to. */
    private fun onRowClicked(row: FileRow) {
        val bar = selectionBar
        if (bar != null && bar.active) {
            bar.toggle(row.path)
            return
        }
        playFrom(row)
    }

    /**
     * Plays the song and makes the list it belongs to the queue.
     *
     * The queue is the list as it is on screen, so a filtered view plays only
     * what the user can see and a playlist plays all of itself.
     */
    private fun playFrom(row: FileRow) {
        val tracks = visibleRows.map { it.track }
        val index = tracks.indexOfFirst { it.path == row.path }
        if (index < 0) return
        player.playTracks(tracks, index, sourceTitle = target.title(requireContext()))
        (requireActivity() as MainActivity).showPlayer()
    }

    /** Takes the song out of the playlist that is open. */
    private fun removeFromPlaylist(track: Track) {
        val id = (target as? SongTarget.Playlist)?.id ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            app.database.playlistTrackDao().removeAndCompact(id, track.path)
        }
    }

    override fun onDestroyView() {
        binding?.detailList?.adapter = null
        adapter = null
        selectionBar = null
        actionSheet = null
        filterChips = null
        binding = null
        super.onDestroyView()
    }

    companion object {
        /** The tag of this screen inside the Songs tab. */
        const val TAG = "SongDetailFragment"

        /** Opens [target] in a detail screen. */
        fun newInstance(target: SongTarget): SongDetailFragment =
            SongDetailFragment().apply {
                arguments = SongTarget.argumentsFor(target)
            }
    }
}
