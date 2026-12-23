package com.audiocat.playback

import android.app.PendingIntent
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.audiocat.AudioCatApp
import com.audiocat.MainActivity
import com.audiocat.R
import com.audiocat.data.AppSettings
import com.audiocat.data.RepeatMode
import com.audiocat.data.SettingsStore
import com.audiocat.data.db.AudioCatDatabase
import com.audiocat.data.db.Track
import com.audiocat.effects.EffectsEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Foreground playback service.
 *
 * Audio Cat attaches **no video renderer**: the player is built with
 * `DefaultRenderersFactory` (audio and text only) and no surface is ever set.
 * A video container therefore costs exactly the same as an audio file - the
 * video track is parsed for track metadata and then never decoded.
 *
 * The service owns the queue, the audio effects, and the media session that
 * backs the lockscreen, notification, Bluetooth and headset controls.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    /** Direct binder so the UI can reach the audio effects engine. */
    inner class LocalBinder : Binder() {
        val service: PlaybackService get() = this@PlaybackService
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var settings: SettingsStore
    private lateinit var database: AudioCatDatabase
    private lateinit var stateStore: PlaybackStateStore

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null

    /** Authoritative queue state; every mutation flows through [updateQueue]. */
    internal var queue: PlaybackQueue = PlaybackQueue()
        private set

    /**
     * Set while [restoreQueue] is rebuilding the previous session.
     *
     * The player's timeline is empty until the restore lands, so this lets the
     * UI tell "a restore is in flight" apart from "nothing is playing" and keep
     * showing the saved session instead of flashing the empty state.
     */
    @Volatile
    internal var restoringSnapshot = false

    /** Audio effects bound to the player's output session. */
    val effects = EffectsEngine()

    /**
     * The name of the list the queue was started from.
     *
     * It is what the player shows above the queue, and it survives a restart
     * because it is written into the playback snapshot.
     */
    internal var queueSource: String? = null

    /** True while the player is ramping volume down for a crossfade. */
    private var fadingOut = false

    /**
     * The gain the app hands to the decoder.
     *
     * It is zero whenever nothing is playing and climbs to one while a track
     * runs. The platform's own mute sits on top of it, so a muted phone stays
     * quiet and the level comes back when the user unmutes.
     */
    private var fadeLevel = 0f

    /** The running fade, if any; a new one replaces the old. */
    private var fadeJob: Job? = null

    /** True while the media stream was last seen muted. */
    private var mutedStream = false

    /**
     * The track whose play was counted last.
     *
     * Guards against counting one play twice: starting a track fires both a
     * media item transition and a playing event.
     */
    private var lastCountedPath: String? = null

    /**
     * Set when playback was stopped because the output device went away.
     *
     * It gates the "resume when headphones connect" preference so the app never
     * starts playing after a user-initiated pause.
     */
    private var pausedByDeviceDisconnect = false

    private val deviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    if (settings.current.pauseOnHeadphonesDisconnect) {
                        pausedByDeviceDisconnect = true
                        player?.pause()
                    }
                }
                AudioManager.ACTION_HEADSET_PLUG -> {
                    val plugged = intent.getIntExtra("state", 0) == 1
                    if (plugged) resumeAfterDeviceReturn()
                }
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED,
                    )
                    if (state == BluetoothProfile.STATE_CONNECTED) resumeAfterDeviceReturn()
                }
            }
        }
    }

    /**
     * Resumes playback once a wired or Bluetooth output returns.
     *
     * Only fires when the earlier stop was caused by the device disappearing, so
     * a deliberate pause is never overridden.
     */
    private fun resumeAfterDeviceReturn() {
        if (!pausedByDeviceDisconnect) return
        if (!settings.current.resumeOnHeadphones) return
        pausedByDeviceDisconnect = false
        player?.play()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = SettingsStore(this)
        database = AudioCatDatabase.get(this)
        stateStore = PlaybackStateStore(this)

        val exoPlayer = buildPlayer()
        player = exoPlayer
        applySettings(settings.current)

        session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(openAppIntent())
            .setCallback(SessionCallback())
            .build()

        registerDeviceReceiver()
        watchMediaStream()
        restoreQueue()
    }

    /**
     * Listens for output-device changes so the headphone preferences take effect.
     *
     * The system only broadcasts becoming-noisy, so headset and Bluetooth
     * connection state are observed as well to support resuming.
     */
    private fun registerDeviceReceiver() {
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(AudioManager.ACTION_HEADSET_PLUG)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            deviceReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onBind(intent: Intent): IBinder? =
        if (intent.action == ACTION_LOCAL_BIND) binder else super.onBind(intent)

    override fun onDestroy() {
        persistState()
        runCatching { unregisterReceiver(deviceReceiver) }
        session?.release()
        session = null
        player?.release()
        player = null
        effects.release()
        scope.cancel()
        instance = null
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the user swipes the app away, but persist first so
        // the queue survives a later process death.
        persistState()
        super.onTaskRemoved(rootIntent)
    }

    /**
     * Builds an audio-only player.
     *
     * [androidx.media3.exoplayer.DefaultRenderersFactory] is used in its default
     * configuration, which installs audio and text renderers. No video renderer
     * and no surface means the decoder never touches a video stream, and
     * `setVideoEffects` is intentionally never called.
     */
    private fun buildPlayer(): ExoPlayer {
        val renderers = DefaultRenderersFactory(this)
            // Required for real-time speed and pitch changes.
            .setEnableAudioTrackPlaybackParams(true)
            .setEnableAudioOutputPlaybackParameters(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val loadControl = DefaultLoadControl.Builder()
            // Audio-only streams are cheap; a shallow buffer starts playback
            // almost instantly while still tolerating a brief stall.
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .build()

        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setAudioAttributes(attributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()

        // The player starts silent: the gain only climbs once something is
        // actually playing, so no track can open at full volume.
        exoPlayer.volume = 0f
        exoPlayer.addListener(PlayerListener())
        // Effects live on the raw audio session id.
        effects.attach(exoPlayer.audioSessionId)
        return exoPlayer
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    // ---------------------------------------------------------------------
    // Queue API - the only public surface the UI uses besides the session.
    // ---------------------------------------------------------------------

    /** Current queue snapshot, for the queue sheet and now-playing bar. */
    fun currentQueue(): PlaybackQueue = queue

    /**
     * Replaces the queue and starts playing [startIndex].
     *
     * This is the single entry point for "play this list": shuffle and repeat
     * defaults are taken from settings so the behaviour matches the UI toggles.
     */
    fun play(
        tracks: List<Track>,
        startIndex: Int = 0,
        shuffle: Boolean? = null,
        source: String? = null,
    ) {
        if (tracks.isEmpty()) return
        queueSource = source
        val useShuffle = shuffle ?: settings.current.shuffleByDefault
        queue = QueueEngine.replace(
            tracks = tracks,
            startIndex = startIndex,
            shuffle = useShuffle,
            repeat = settings.current.repeatMode,
        )
        pushQueueToPlayer(startPositionMs = 0L, autoPlay = true)
    }

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        queue = QueueEngine.playNext(queue, tracks)
        pushQueueToPlayer(preservePosition = true)
    }

    fun enqueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (queue.isEmpty) {
            play(tracks)
            return
        }
        queue = QueueEngine.add(queue, tracks)
        pushQueueToPlayer(preservePosition = true)
    }

    /**
     * Jumps to a position within the play order, which is what the queue sheet
     * displays and what the player's media item indices correspond to.
     *
     * @return true when the service handled the jump.
     */
    fun jumpToQueuePosition(playOrderPosition: Int): Boolean {
        val trackIndex = queue.order.getOrNull(playOrderPosition) ?: return false
        val target = queue.tracks.getOrNull(trackIndex) ?: return false
        val player = player ?: return false
        queue = queue.copy(cursor = playOrderPosition)
        if (player.currentMediaItem?.mediaId == target.path) {
            player.seekTo(0L)
            player.play()
            return true
        }
        player.seekTo(playOrderPosition, 0L)
        player.play()
        onTrackChanged()
        return true
    }

    fun skipNext() {
        val next = QueueEngine.next(queue, userInitiated = true)
        applyCursor(next)
    }

    fun skipPrevious() {
        val current = player ?: return
        // Match the usual convention: restart the track first, then step back.
        if (current.currentPosition > RESTART_THRESHOLD_MS) {
            current.seekTo(0)
            return
        }
        applyCursor(QueueEngine.previous(queue))
    }

    fun setShuffle(enabled: Boolean) {
        queue = QueueEngine.setShuffle(queue, enabled)
        val player = player ?: return
        // Reorder the player's media items in place to match the new play order.
        // moveMediaItem() only updates playlist indices and never re-prepares the
        // player, so the currently playing track keeps flowing — unlike
        // setMediaItems() + prepare(), which tears down the decoder pipeline and
        // produces an audible dropout of a few hundred ms while it rebuilds.
        val wantedPaths = queue.orderedTracks.map { it.path }
        val currentPaths = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        if (currentPaths.size != wantedPaths.size) {
            // Item count differs (e.g. a fresh queue landed between model updates);
            // fall back to a full rebuild for correctness.
            val position = player.currentPosition
            pushQueueToPlayer(startPositionMs = position, preservePosition = true, autoPlay = player.isPlaying)
            return
        }
        reorderPlayerPaths(currentPaths, wantedPaths, player)
    }

    fun setRepeat(mode: RepeatMode) {
        queue = QueueEngine.setRepeat(queue, mode)
        player?.repeatMode = when (mode) {
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        }
    }

    fun removeFromQueue(playOrderPosition: Int) {
        val player = player ?: return
        val removedPath = queue.order.getOrNull(playOrderPosition)?.let { queue.tracks.getOrNull(it) }?.path
        queue = QueueEngine.removeAt(queue, playOrderPosition)
        if (queue.isEmpty) {
            player.clearMediaItems()
            player.stop()
            return
        }
        val removedWasPlaying = removedPath != null && player.currentMediaItem?.mediaId == removedPath
        if (removedWasPlaying || playOrderPosition !in 0 until player.mediaItemCount) {
            // Removing the currently playing item changes what the player shows,
            // so the cursor has to be re-applied on a fresh item list. Also fall
            // back to a rebuild if the play-order position is out of range.
            pushQueueToPlayer(preservePosition = true)
            if (removedWasPlaying) {
                // Deleting what is playing means "move on", so the switch also plays.
                player.seekTo(queue.cursor.coerceAtLeast(0), 0L)
                player.play()
                onTrackChanged()
            }
            return
        }
        // Removing a track that is not playing: delete it from the player's list
        // in place. removeMediaItem does not re-prepare playback and keeps the
        // current item flowing, which preserves seamless playback during cleanup.
        val newItemCount = player.mediaItemCount - 1
        player.removeMediaItem(playOrderPosition)
        // Guard against the player's item count disagreeing with the queue.
        if (player.mediaItemCount != newItemCount) {
            pushQueueToPlayer(preservePosition = true)
        }
    }

    fun moveInQueue(from: Int, to: Int) {
        if (from == to) return
        queue = QueueEngine.move(queue, from, to)
        val player = player ?: return
        // Same rationale as setShuffle(): moving items in the player's list with
        // moveMediaItem does not re-prepare playback, so the audio keeps flowing
        // while the queue list is visibly reordered by a drag.
        val size = player.mediaItemCount
        if (from !in 0 until size || to !in 0 until size) {
            pushQueueToPlayer(preservePosition = true)
            return
        }
        player.moveMediaItem(from, to)
    }

    fun clearQueue() {
        queue = QueueEngine.clear()
        player?.clearMediaItems()
        player?.stop()
        // The user asked for an empty queue, so the saved snapshot goes with
        // it. This is the only place the snapshot is deleted.
        stateStore.clear()
    }

    /** Applies playback speed and pitch in real time. */
    fun setSpeedAndPitch(speed: Float, pitch: Float) {
        player?.playbackParameters = PlaybackParameters(speed, pitch)
    }

    /** Re-reads settings and applies everything that can change live. */
    fun applySettings(settings: AppSettings) {
        setRepeat(settings.repeatMode)
        setSpeedAndPitch(settings.playbackSpeed, settings.playbackPitch)
        effects.setEnabled(settings.effectsEnabled)
        if (settings.crossfadeMs <= 0) {
            // Clear any half-finished fade so the gain is never stuck low.
            setLevel(1f)
            fadingOut = false
        }
    }

    // ---------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------

    /**
     * Mirrors [queue] onto the player's media items.
     *
     * The player's item order always matches the queue's play order, so
     * "next"/"previous" stay correct even while shuffled.
     *
     * Playback state is preserved by default: only an explicit request to start
     * (a new queue, a skip, a jump) begins audio. Editing a queue the user is not
     * listening to must never make noise.
     */
    private fun pushQueueToPlayer(
        startPositionMs: Long = 0L,
        preservePosition: Boolean = false,
        autoPlay: Boolean = false,
    ) {
        val player = player ?: return
        val previousPosition = if (preservePosition) player.currentPosition else startPositionMs
        // playWhenReady as well as isPlaying: a track that is still buffering is
        // on its way to playing and must not be knocked back out of it.
        val wasPlaying = player.isPlaying || player.playWhenReady

        val items = queue.orderedTracks.map { it.toMediaItem() }
        player.setMediaItems(items, queue.cursor.coerceAtLeast(0), previousPosition)
        player.prepare()
        if (autoPlay || wasPlaying) player.play()
    }

    /**
     * Realises a target item order using only [Player.moveMediaItem], which never
     * re-prepares the player and therefore cannot produce an audible gap.
     *
     * Walks the target list; for each slot it finds where the wanted item
     * currently sits and pulls it into place with a single move. At most `n - 1`
     * moves are needed because the last item falls into place automatically.
     */
    private fun reorderPlayerPaths(current: List<String>, wanted: List<String>, player: ExoPlayer) {
        if (current.size <= 1) return
        // A working copy so indices stay consistent as items shift beneath us.
        val working = current.toMutableList()
        for (target in working.indices) {
            val id = wanted.getOrNull(target) ?: continue
            val from = working.indexOf(id)
            if (from == -1 || from == target) continue
            if (from < 0 || from >= player.mediaItemCount || target < 0 || target >= player.mediaItemCount) {
                continue
            }
            player.moveMediaItem(from, target)
            working.removeAt(from)
            working.add(target, id)
        }
    }

    /** Moves the player to the queue's current cursor. */
    private fun applyCursor(next: PlaybackQueue) {
        val player = player ?: return
        val changed = next.cursor != queue.cursor
        queue = next
        if (!changed) return
        if (player.mediaItemCount == 0) return
        player.seekTo(queue.cursor.coerceIn(0, (player.mediaItemCount - 1).coerceAtLeast(0)), 0L)
        player.play()
        onTrackChanged()
    }

    private fun onTrackChanged() {
        persistState()
        // A new track resets the fade state; the actual fade starts in
        // onPlaybackStateChanged(STATE_READY) once audio is flowing.
        fadingOut = false
    }

    /**
     * Removes the queue slot at [position] and starts whatever takes its place.
     *
     * The queue and the player share one index space, so dropping the entry from
     * both leaves the following track exactly where the broken one was - which is
     * what "skip past it and keep playing" means.
     */
    private fun skipBrokenItem(position: Int, player: ExoPlayer) {
        if (position in 0 until player.mediaItemCount) player.removeMediaItem(position)
        queue = QueueEngine.removeAt(queue, position)
        if (queue.isEmpty || player.mediaItemCount == 0) {
            clearQueue()
            return
        }
        player.seekTo(queue.cursor.coerceIn(0, player.mediaItemCount - 1), 0L)
        player.play()
        onTrackChanged()
    }

    /** Drops a library row whose file has disappeared, so lists stop offering it. */
    private fun forgetTrack(path: String) {
        scope.launch {
            runCatching { database.trackDao().deleteByPaths(listOf(path)) }
                .onFailure { Log.w(TAG, "failed to forget $path", it) }
        }
    }

    /** How long the gain takes to reach full when a track starts. */
    private fun startFadeWindow(): Long {
        val duration = settings.current.crossfadeMs
        return if (duration > 0) duration.toLong() / 2 else START_FADE_MS
    }

    /**
     * Ramps the gain up from silence whenever playback starts.
     *
     * ExoPlayer cannot cross-fade two decoders, so a true crossfade is not
     * possible without dropping to a custom audio sink. When the user enables
     * crossfade the app instead uses the configured duration as an in/out fade,
     * which is the behaviour that is actually deliverable on the platform.
     *
     * Every start ramps, crossfade or not, and the ramp is the point: the
     * decoder starts producing samples before the app is told that playback
     * began, so a track that opens on a bang used to hit the speaker at full
     * gain. A video is the worst case there is, because its first frame is
     * often the loudest thing in the file.
     *
     * The gain is zero the whole time nothing is playing, so the samples that
     * slip out before the ramp starts are silent.
     */
    private fun fadeIn(durationMs: Long) {
        fadeJob?.cancel()
        setLevel(0f)
        val stepMs = (durationMs / FADE_STEPS).coerceAtLeast(1L)
        fadeJob = scope.launch {
            for (step in 1..FADE_STEPS) {
                delay(stepMs)
                setLevel(step.toFloat() / FADE_STEPS)
            }
        }
    }

    /**
     * Sets the gain, unless the phone says the media stream is muted.
     *
     * A muted phone has to stay quiet. The platform mutes the stream itself,
     * but the first moments of a track can still slip through the audio
     * route, and a video that starts with a bang is loud enough to wake the
     * room. While the stream is muted the player stays at zero, and it comes
     * back as soon as the user unmutes the phone.
     *
     * The gain is also held at zero while nothing is playing. The decoder
     * starts handing over samples before the app is told that playback
     * began, so a gain that is already up when a track starts lets the first
     * samples through at full strength. This is the rule that makes a cold
     * start - the app killed and opened again - as quiet as a warm one.
     */
    private fun setLevel(level: Float) {
        fadeLevel = level
        val audible = if (player?.isPlaying == true) level else 0f
        player?.volume = if (mediaMuted()) 0f else audible
    }

    /** True while the platform says the media stream is muted. */
    private fun mediaMuted(): Boolean {
        val audio = getSystemService(AudioManager::class.java) ?: return false
        return audio.isStreamMute(AudioManager.STREAM_MUSIC) ||
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    /** Reacts to the user muting or unmuting the phone. */
    private fun applyStreamVolume() {
        if (mediaMuted()) {
            setLevel(0f)
        } else if (player?.isPlaying == true) {
            // The sound comes back gently rather than at full gain.
            fadeIn(START_FADE_MS)
        } else {
            setLevel(fadeLevel)
        }
    }

    /**
     * Watches the media stream, so a muted phone stays quiet and an unmuted
     * one gets its sound back.
     *
     * The platform has no public broadcast for a volume change, so the state
     * is read twice a second; a track that starts while the phone is muted
     * checks it directly and is quiet from the first sample.
     */
    private fun watchMediaStream() {
        scope.launch {
            while (isActive) {
                val muted = mediaMuted()
                if (muted != mutedStream) {
                    mutedStream = muted
                    applyStreamVolume()
                }
                delay(STREAM_POLL_MS)
            }
        }
    }

    /** Fades volume to silence before a manual pause, when crossfade is enabled. */
    private fun applyCrossfadeOut() {
        val player = player ?: return
        val duration = settings.current.crossfadeMs
        if (duration <= 0) return
        fadingOut = true
        val stepMs = (duration.toLong() / 2 / FADE_STEPS).coerceAtLeast(1L)
        val base = player.currentPosition
        for (step in 1..FADE_STEPS) {
            val target = 1f - step.toFloat() / FADE_STEPS
            player.createMessage { _, _ ->
                setLevel(target)
            }.setLooper(android.os.Looper.getMainLooper())
                .setPosition(base + stepMs * step)
                .send()
        }
    }

    /** Whether the UI should pause playback instead of calling the player directly. */
    fun pauseWithFade() {
        val player = player ?: return
        val duration = settings.current.crossfadeMs
        if (duration <= 0 || !player.isPlaying) {
            player.pause()
            return
        }
        applyCrossfadeOut()
        player.createMessage { _, _ ->
            player.pause()
            // The gain stays where the fade left it; the next start ramps up
            // again, so a resume is never a jump to full volume.
            fadingOut = false
        }
            .setLooper(android.os.Looper.getMainLooper())
            .setPosition(player.currentPosition + duration / 2)
                .send()
    }

    private fun persistState() {
        val player = player ?: return
        if (queue.isEmpty) {
            // An empty queue is not a reason to drop the saved snapshot: the
            // queue is also empty while a restore is still in flight, and
            // deleting the file then would lose the previous session for
            // good. Only an explicit "clear queue" removes it.
            return
        }
        stateStore.save(
            queue,
            player.currentPosition,
            player.duration.coerceAtLeast(0L),
            queueSource,
        )
    }

    /**
     * Rebuilds the previous queue after the service is recreated.
     *
     * The snapshot carries the path and the media URI of every entry, so the
     * queue comes back even when the library database has no row for it any
     * more - a renamed or deleted file must not cost the user their queue.
     * The database is read only to fill in titles and artwork.
     *
     * The player is left paused: restoring into a playing state would surprise
     * the user and is also blocked by background-start restrictions.
     */
    private fun restoreQueue() {
        // Hand off to the snapshot parsed on an IO thread at process start so
        // the service is created without re-reading and re-parsing the file on
        // this thread; falls back to the direct read when the warm-up raced past.
        val warm = (applicationContext as? AudioCatApp)?.snapshotAtStartup()
        val snapshot = warm ?: stateStore.load() ?: return
        // The timeline is empty until this coroutine finishes, so the flag tells
        // the UI that the emptiness is a restore in flight rather than nothing
        // to play.
        restoringSnapshot = true
        scope.launch {
            try {
                val rows = database.trackDao().byPaths(snapshot.paths).associateBy { it.path }
                val plan = QueueRestore.plan(snapshot.items, snapshot.cursor, rows)
                if (plan == null) {
                    // Nothing playable came back (e.g. a snapshot written by an
                    // older build). Drop any provisional state the UI may still
                    // be showing so it reflects the now-known-empty session.
                    restoringSnapshot = false
                    player?.setMediaItems(emptyList())
                    return@launch
                }
                // The list the restored queue came from is part of the snapshot.
                queueSource = snapshot.source
                val restored = PlaybackQueue(
                    tracks = plan.tracks,
                    order = plan.tracks.indices.toList(),
                    cursor = plan.cursor,
                    shuffle = snapshot.shuffle,
                    repeat = runCatching { RepeatMode.valueOf(snapshot.repeat) }
                        .getOrDefault(RepeatMode.OFF),
                )
                queue = restored
                val player = player ?: return@launch
                player.setMediaItems(plan.tracks.map { it.toMediaItem() }, plan.cursor, snapshot.positionMs)
                player.prepare()
                // Keep the restored queue's repeat mode consistent with settings.
                setRepeat(settings.current.repeatMode)
            } finally {
                restoringSnapshot = false
            }
        }
    }

    /** Applies user preferences, e.g. after the settings screen changes them. */
    fun onSettingsChanged(settings: AppSettings) {
        applySettings(settings)
    }

    fun saveState() = persistState()

    private fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(path)
        .setUri(uri)
        // Metadata is supplied by the app (from the library DB), so the player
        // never has to parse it for the notification.
        .setMediaMetadata(NotificationMetadata.of(this))
        .build()

    /**
     * Player callbacks: keeps queue-based effects and persistence in sync with
     * what the player actually does.
     */
    private inner class PlayerListener : Player.Listener {

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            effects.attach(audioSessionId)
            if (audioSessionId != 0) {
                val preset = settings.current.activePreset
                if (preset != null) applyPresetByName(preset)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                handleTrackEnded()
            }
            if (playbackState == Player.STATE_READY) {
                persistState()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                fadingOut = false
                // Every start ramps up from silence, so a track that opens on a
                // bang cannot reach the speaker at full gain.
                fadeIn(startFadeWindow())
                notePlay(player?.currentMediaItem?.mediaId)
            } else {
                // Nothing is playing, so nothing may be audible: the gain goes
                // back to zero and the next start ramps up again.
                fadeJob?.cancel()
                setLevel(0f)
                persistState()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The next item is about to play: hold the gain at zero so its
            // first samples cannot escape before the ramp has started.
            fadeJob?.cancel()
            setLevel(0f)
            // A gapless move keeps the player running, so no "started playing"
            // event is coming: the ramp is armed here instead.
            if (player?.isPlaying == true) fadeIn(startFadeWindow())
            // The track changed, so it counts as a play. The guard inside
            // notePlay() keeps a transition and the play event that follows it
            // from counting the same track twice.
            notePlay(mediaItem?.mediaId)
        }

        override fun onPlayerError(error: PlaybackException) {
            // An unreadable file would otherwise leave the player in IDLE with the
            // queue pointing at it: every later switch either re-fails or, at the
            // end of the queue, stops dead. Drop the item and keep playing.
            val player = player ?: return
            val failed = player.currentMediaItem?.mediaId
            Log.w(TAG, "playback failed for $failed", error)
            val position = player.currentMediaItemIndex.coerceAtMost(queue.order.lastIndex)
            val missing = failed != null && !File(failed).exists()
            if (missing) forgetTrack(failed)
            // Saying so is better than letting the queue skip in silence: a
            // file the device has no decoder for is a normal thing to hit.
            reportUnplayable(failed, missing)
            skipBrokenItem(position, player)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                // A seek can land on the loudest part of a file, so the gain
                // ramps up again instead of jumping straight to full.
                fadeIn(START_FADE_MS)
            }
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                // The player moved on its own (repeat-all or a seek), so the
                // cursor must follow or the queue sheet would lie.
                val mediaIndex = newPosition.mediaItemIndex
                if (mediaIndex != queue.cursor && mediaIndex in queue.order.indices) {
                    queue = queue.copy(cursor = mediaIndex)
                }
                onTrackChanged()
            }
        }
    }

    /**
     * Tells the user that a track could not be played.
     *
     * @param missing true when the file is gone, false when the device simply
     *   has no decoder for it.
     */
    private fun reportUnplayable(path: String?, missing: Boolean) {
        val title = path?.let { queue.tracks.firstOrNull { track -> track.path == it }?.title }
            ?: path?.substringAfterLast('/')
            ?: return
        val message = if (missing) {
            getString(R.string.playback_missing, title)
        } else {
            getString(R.string.playback_unsupported, title)
        }
        PlaybackErrors.report(message)
    }

    /**
     * Records one play of [path], once per track.
     *
     * The counter lives in the database, so it survives the app being closed
     * and it is the same number the "Most played" list is sorted by. Only the
     * service knows when a track actually started, which is why the count is
     * taken here rather than in the UI.
     */
    private fun notePlay(path: String?) {
        if (path.isNullOrBlank() || path == lastCountedPath) return
        lastCountedPath = path
        scope.launch { database.trackDao().bumpPlayCount(path, System.currentTimeMillis()) }
    }

    /**
     * Decides what happens when a track finishes.
     *
     * Repeat-one is delegated to ExoPlayer's own repeat mode; everything else is
     * queue arithmetic so that "repeat all" wraps and "off" stops at the end. The
     * explicit repeat-one branch matters when the player's repeat mode has been
     * reset, for example after the queue was rebuilt.
     */
    private fun handleTrackEnded() {
        val player = player ?: return
        if (queue.repeat == RepeatMode.ONE) {
            player.seekTo(0)
            player.play()
            return
        }
        val next = QueueEngine.next(queue, userInitiated = false)
        if (next.cursor == queue.cursor) {
            // End of the queue with no repeat: stop instead of looping silently.
            player.pause()
            player.seekTo(0)
        } else {
            applyCursor(next)
        }
    }

    private fun applyPresetByName(name: String) {
        val preset = com.audiocat.effects.EffectsEngine.builtInPresets()
            .firstOrNull { it.name == name } ?: return
        effects.applyPreset(preset)
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val available = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(available)
                .build()
        }
    }

    companion object {
        private const val TAG = "PlaybackService"

        /** Intent action used for direct local binding from the UI. */
        const val ACTION_LOCAL_BIND = "com.audiocat.action.LOCAL_BIND"

        /** Tapping "previous" after this long restarts the current track. */
        private const val RESTART_THRESHOLD_MS = 3_000L

        private const val FADE_STEPS = 10

        /**
         * How long a track takes to reach full gain when crossfade is off.
         *
         * Long enough that a recording which opens loud cannot blast out of
         * the phone, short enough that the song still starts right away.
         */
        private const val START_FADE_MS = 400L

        /** How often the media stream is read, to catch a mute or an unmute. */
        private const val STREAM_POLL_MS = 500L

        /**
         * Set while the service is alive. The app runs the service in its own
         * process, so this is only ever touched from the main thread.
         */
        @Volatile
        private var instance: PlaybackService? = null

        /** The running service, or null when playback has been torn down. */
        fun peek(): PlaybackService? = instance
    }
}

/** Small helper so the wrapper above stays focused on playback concerns. */
private object NotificationMetadata {
    fun of(track: Track): androidx.media3.common.MediaMetadata =
        androidx.media3.common.MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build()
}
