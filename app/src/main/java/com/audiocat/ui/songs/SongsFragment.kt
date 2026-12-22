package com.audiocat.ui.songs

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.audiocat.AudioCatApp
import com.audiocat.MainActivity
import com.audiocat.R
import com.audiocat.data.db.Playlist
import com.audiocat.data.db.Track
import com.audiocat.databinding.FragmentSongsBinding
import com.audiocat.playback.PlayerConnection
import com.audiocat.ui.common.Formatters
import com.audiocat.ui.common.settleUpdates
import com.audiocat.ui.playing.observePlaylistRows
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The Lists tab: everything that can be played.
 *
 * The lists the app owns come first, gathered in one bordered group: all the
 * music, the most played songs, and what was played last. Under them are the
 * lists the user made, one wide row each, and a button that makes a new one.
 * Every card can be played without opening it first.
 */
class SongsFragment : Fragment(R.layout.fragment_songs) {

    private var binding: FragmentSongsBinding? = null
    private var tileAdapter: PlaylistTileAdapter? = null

    private val app get() = AudioCatApp.get()

    private val player: PlayerConnection
        get() = (requireActivity() as MainActivity).player

    /** Leaves the open list and returns to the grid. */
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            childFragmentManager.popBackStack()
        }
    }

    /** Keeps the grid and the open list in step with the back stack. */
    private val backStackListener = FragmentManager.OnBackStackChangedListener {
        syncDetailVisibility()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = FragmentSongsBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = binding ?: return
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
        childFragmentManager.addOnBackStackChangedListener(backStackListener)
        setUpTiles(binding)
        observeLibrary(binding)
        syncDetailVisibility()
    }

    /** The folder with the user's own playlists and the system tiles. */
    private fun setUpTiles(binding: FragmentSongsBinding) {
        val adapter = PlaylistTileAdapter(
            onOpen = { playlist -> openDetail(SongTarget.Playlist(playlist.id, playlist.name)) },
            onPlay = ::playPlaylist,
            onMenu = { playlist -> PlaylistEditor.promptActions(this, playlist) },
        )
        tileAdapter = adapter
        // One wide row per playlist: the name deserves the whole width.
        binding.playlistTiles.layoutManager = LinearLayoutManager(requireContext())
        binding.playlistTiles.settleUpdates()
        binding.playlistTiles.adapter = adapter

        binding.tileAllMusic.setOnClickListener { openDetail(SongTarget.AllMusic) }
        binding.tileAllMusicPlay.setOnClickListener { playSystemList(SongTarget.AllMusic) }
        binding.tileMostPlayed.setOnClickListener { openDetail(SongTarget.MostPlayed) }
        binding.tileMostPlayedPlay.setOnClickListener { playSystemList(SongTarget.MostPlayed) }
        binding.tileRecent.setOnClickListener { openDetail(SongTarget.Recent) }
        binding.tileRecentPlay.setOnClickListener { playSystemList(SongTarget.Recent) }
        binding.fabNewPlaylist.setOnClickListener { PlaylistEditor.promptCreate(this) }
    }

    /** Keeps the tiles and the storage summary up to date. */
    private fun observeLibrary(binding: FragmentSongsBinding) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        app.database.observePlaylistRows(),
                        app.database.trackDao().observeVisibleCount(),
                    ) { rows, libraryCount -> rows to libraryCount }
                        .collect { (rows, libraryCount) ->
                            tileAdapter?.submitList(
                                rows.map { PlaylistTile(it.playlist, it.trackCount) },
                            )
                            binding.playlistsEmpty.isVisible = rows.isEmpty()
                            binding.playlistTiles.isVisible = rows.isNotEmpty()
                            binding.tileAllMusicCount.text = resources.getQuantityString(
                                R.plurals.playlist_track_count,
                                libraryCount,
                                libraryCount,
                            )
                        }
                }
                launch {
                    // How many songs were really played, not how many the
                    // library holds: on a fresh install both lists are empty.
                    combine(
                        app.database.trackDao().observePlayedCount(),
                        app.database.trackDao().observeRecentlyPlayedCount(),
                    ) { played, recent -> played to recent }
                        .collect { (played, recent) ->
                            binding.tileMostPlayedCount.text = resources.getQuantityString(
                                R.plurals.playlist_track_count,
                                minOf(played, MOST_PLAYED_LIMIT),
                                minOf(played, MOST_PLAYED_LIMIT),
                            )
                            binding.tileRecentCount.text = resources.getQuantityString(
                                R.plurals.playlist_track_count,
                                minOf(recent, MOST_PLAYED_LIMIT),
                                minOf(recent, MOST_PLAYED_LIMIT),
                            )
                        }
                }
                launch {
                    combine(
                        app.database.trackDao().observeTotalSize(),
                        app.database.trackDao().observeTotalCount(),
                    ) { size, count -> size to count }
                        .collect { (size, count) ->
                            binding.storageSummary.text = resources.getQuantityString(
                                R.plurals.settings_storage,
                                count,
                                Formatters.fileSize(size),
                                count,
                            )
                        }
                }
            }
        }
    }

    /**
     * Opens the songs of one list.
     *
     * The list fades in over the grid and fades out into it again on the way
     * back. It does not slide: the app has one visual language, flat and
     * quiet, and a screen that flies sideways belongs to another one.
     */
    private fun openDetail(target: SongTarget) {
        childFragmentManager.beginTransaction()
            .setCustomAnimations(
                R.anim.screen_fade_in,
                R.anim.screen_fade_out,
                R.anim.screen_fade_in,
                R.anim.screen_fade_out,
            )
            .replace(R.id.detailContainer, SongDetailFragment.newInstance(target))
            .addToBackStack(null)
            .commit()
        syncDetailVisibility()
    }

    /** Plays a playlist without opening it. */
    private fun playPlaylist(playlist: Playlist) {
        viewLifecycleOwner.lifecycleScope.launch {
            val tracks = app.database.playlistTrackDao().tracksOnce(playlist.id)
            startPlayback(tracks, playlist.name)
        }
    }

    /** Plays one of the system lists without opening it. */
    private fun playSystemList(target: SongTarget) {
        viewLifecycleOwner.lifecycleScope.launch {
            val tracks = target.loadTracks(app.database)
            startPlayback(tracks, target.title(requireContext()))
        }
    }

    /** Hands the list to the player and shows the player tab. */
    private fun startPlayback(tracks: List<Track>, title: String) {
        if (tracks.isEmpty()) {
            Snackbar.make(requireView(), R.string.playlist_empty_cannot_play, Snackbar.LENGTH_SHORT)
                .show()
            return
        }
        player.playTracks(tracks, 0, sourceTitle = title)
        (requireActivity() as MainActivity).showPlayer()
    }

    /**
     * Shows the grid or the open list, whichever the back stack says.
     *
     * The container of the open list stays visible even while the list is
     * closing: the list fades out over the grid, and the grid is what it fades
     * into. Hiding the container would cut that movement in half.
     */
    private fun syncDetailVisibility() {
        val open = childFragmentManager.backStackEntryCount > 0
        binding?.homeRoot?.isVisible = !open
        binding?.detailContainer?.isVisible = true
        // A list is made from the home screen, not from inside another list:
        // the button belongs to the level the user is standing on.
        binding?.fabNewPlaylist?.isVisible = !open
        backCallback.isEnabled = open
    }

    override fun onDestroyView() {
        childFragmentManager.removeOnBackStackChangedListener(backStackListener)
        binding?.playlistTiles?.adapter = null
        tileAdapter = null
        binding = null
        super.onDestroyView()
    }
}
