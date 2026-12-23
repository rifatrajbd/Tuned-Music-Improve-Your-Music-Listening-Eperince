package com.tunedplus.music.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Reads the playing song's time and real length (0 = not known yet) straight from the player, in ms. */
class SongClock(val position: () -> Long, val length: () -> Long)

/**
 * App-side bridge to [PlaybackService].
 *
 * The whole queue lives in the player itself (as items with full metadata and placeholder
 * URIs the service resolves on demand — see [PlaybackQueueStore]). That keeps the media
 * notification, lock screen and headset/Bluetooth controls in sync with the app: they always
 * show the real current song and their next/previous buttons walk the same queue.
 *
 * When the queue runs low, [Recommender] tops it up with a YouTube-Music-style radio.
 */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MusicRepository,
    private val store: PlaybackQueueStore,
    private val recommender: Recommender,
    private val settings: SettingsStore,
    private val effects: PlaybackEffects,
    private val artwork: com.tunedplus.music.data.artwork.ArtworkResolver,
    private val savedQueue: SavedQueue,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var connecting = false

    /** Commands issued before the controller finished connecting — previously these were lost. */
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _queueFlow = MutableStateFlow<List<Track>>(emptyList())
    val queueFlow: StateFlow<List<Track>> = _queueFlow.asStateFlow()
    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex.asStateFlow()

    /** Consecutive resolve/playback failures; bounded so a dead provider can't skip the queue. */
    private var consecutiveFailures = 0
    private val maxConsecutiveFailures = 3
    /** Item already retried once with a fresh stream URL (they expire). */
    private var retriedId: String? = null

    /** One message per song that couldn't be played, for the UI to show briefly. */
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _hasNext = MutableStateFlow(false)
    val hasNext: StateFlow<Boolean> = _hasNext.asStateFlow()

    private val _hasPrevious = MutableStateFlow(false)
    val hasPrevious: StateFlow<Boolean> = _hasPrevious.asStateFlow()

    private val _preferredQuality = MutableStateFlow(AudioQuality.LOSSLESS)
    val preferredQuality: StateFlow<AudioQuality> = _preferredQuality.asStateFlow()

    /** Repeat mode: 0 = off, 1 = repeat all, 2 = repeat one. */
    private val _repeatMode = MutableStateFlow(0)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    /** True while the radio is fetching more songs (UI can show "Loading more…"). */
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    /** Sleep-timer end time (epoch ms), or null when off. */
    private val _sleepTimerEndMs = MutableStateFlow<Long?>(null)
    val sleepTimerEndMs: StateFlow<Long?> = _sleepTimerEndMs.asStateFlow()
    private var sleepJob: Job? = null

    /** Current playback position in ms, polled while playing (drives synced-lyrics highlight). */
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()
    private var positionJob: Job? = null

    /** The song's exact time, for the lyrics: [positionMs] only changes a few times a second. */
    val clock = SongClock(
        position = { controller?.takeIf { it.mediaItemCount > 0 }?.currentPosition ?: _positionMs.value },
        length = { controller?.duration?.takeIf { it > 0 } ?: 0L },
    )

    // --- radio / session signals ------------------------------------------------
    /** Started from a single song (search, home…): always keep the radio going. */
    private var radioMode = false
    private var radioJob: Job? = null
    /** Seed whose radio came back empty — don't hammer the network retrying it. */
    private var radioExhaustedFor: String? = null
    private val sessionPlayed = ArrayDeque<Track>()
    private val skippedArtists = LinkedHashSet<String>()
    private var lastItemId: String? = null

    // --- persistent queue ---------------------------------------------------------
    /** The restored song, until it's first played: showing it again isn't a listen. */
    private var restoredId: String? = null

    init {
        scope.launch {
            combine(_queueFlow, _currentIndex) { queue, _ -> queue }.collectLatest { queue ->
                if (queue.isEmpty()) return@collectLatest // not restored yet
                delay(1000) // let bursts of changes settle
                saveQueue()
            }
        }
        scope.launch {
            settings.settings.map { it.persistentQueue }.distinctUntilChanged().collect { on ->
                if (on) saveQueue() else savedQueue.clear()
            }
        }
    }

    private suspend fun saveQueue() {
        val tracks = _queueFlow.value
        if (tracks.isEmpty() || !settings.settings.value.persistentQueue) return
        savedQueue.save(
            SavedQueue.Snapshot(
                tracks = tracks,
                radio = radioMode,
                index = _currentIndex.value.coerceIn(0, tracks.lastIndex),
                positionMs = controller?.currentPosition ?: _positionMs.value,
            )
        )
    }

    /** Put the last queue back, paused where it was. Nothing is streamed until you press play. */
    private fun restoreQueue() {
        scope.launch {
            val saved = savedQueue.load() ?: return@launch
            val c = controller ?: return@launch
            if (!settings.settings.value.persistentQueue) return@launch
            // Something was started while the file was being read: that wins.
            if (c.mediaItemCount > 0 || _currentTrack.value != null) return@launch
            saved.tracks.forEach(store::remember)
            radioMode = saved.radio
            restoredId = saved.tracks[saved.index].id
            c.setMediaItems(saved.tracks.map(::mediaItem), saved.index, saved.positionMs)
            syncState()
            _positionMs.value = saved.positionMs
        }
    }

    /** Poll only while actually playing — a forever-loop here was a steady battery drain. */
    private fun startPositionUpdates() {
        if (positionJob?.isActive == true) return
        positionJob = scope.launch {
            var ticks = 0
            while (controller?.isPlaying == true) {
                _positionMs.value = controller?.currentPosition ?: 0L
                if (++ticks % 25 == 0) launch { saveQueue() } // every 10 s, in case the app is killed
                delay(400)
            }
        }
    }

    private fun stopPositionUpdates() {
        positionJob?.cancel()
        positionJob = null
        _positionMs.value = controller?.currentPosition ?: 0L
        scope.launch { saveQueue() }
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            syncState()
            if (pending.isEmpty() && c.mediaItemCount == 0) restoreQueue()
            pending.toList().also { pending.clear() }.forEach { it(c) }
        }, MoreExecutors.directExecutor())
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending += block; connect() }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            _isPlaying.value = playing
            if (playing) {
                consecutiveFailures = 0
                startPositionUpdates()
                restoredId?.let { id ->
                    restoredId = null
                    store.track(id)?.let { notePlayed(it) }
                    maybeExtendQueue()
                    prefetchNext()
                }
            } else {
                stopPositionUpdates()
            }
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (item != null && item.mediaId == restoredId) {
                lastItemId = item.mediaId
                syncState()
                _positionMs.value = controller?.currentPosition ?: 0L
                return
            }
            restoredId = null
            // Skip signal: the user jumped away from the previous song within 30 s.
            val prevId = lastItemId
            val prevPos = _positionMs.value
            if (prevId != null && prevId != item?.mediaId &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && prevPos in 1..30_000
            ) {
                store.track(prevId)?.let { addSkippedArtist(Recommender.artistKey(it.artistName)) }
            }
            lastItemId = item?.mediaId
            retriedId = null
            _positionMs.value = 0L
            syncState()

            item?.mediaId?.let(store::track)?.let { notePlayed(it) }
            if (stopAtEndOfSong && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                // Sleep timer "end of this song": the previous song just finished.
                stopAtEndOfSong = false
                _sleepTimerEndMs.value = null
                controller?.pause()
            }
            maybeExtendQueue()
            prefetchNext()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) = syncState()
        override fun onRepeatModeChanged(repeatMode: Int) = syncState()

        override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
            android.util.Log.w("PlayerConnection", "playback error: ${e.message}")
            val c = controller ?: return
            val id = c.currentMediaItem?.mediaId
            // First failure on an item: its cached stream URL may simply have expired.
            if (id != null && retriedId != id) {
                retriedId = id
                store.invalidate(id)
                c.prepare(); c.play()
                return
            }
            onTrackFailed("Couldn't play \"${id?.let(store::track)?.title ?: "this track"}\"")
        }
    }

    private fun notePlayed(t: Track) {
        if (sessionPlayed.lastOrNull()?.id != t.id) {
            sessionPlayed.addLast(t)
            while (sessionPlayed.size > 30) sessionPlayed.removeFirst()
        }
        scope.launch { runCatching { repository.recordPlay(t) } }
    }

    /** Mirror the player's queue/position into the flows the UI observes. */
    private fun syncState() {
        val c = controller ?: return
        val tracks = (0 until c.mediaItemCount).mapNotNull { store.track(c.getMediaItemAt(it).mediaId) }
        _queueFlow.value = tracks
        _currentIndex.value = c.currentMediaItemIndex
        c.currentMediaItem?.mediaId?.let(store::track)?.let { _currentTrack.value = it }
        if (c.mediaItemCount == 0) _currentTrack.value = null
        _hasNext.value = c.hasNextMediaItem()
        _hasPrevious.value = c.hasPreviousMediaItem()
        upgradeArtwork()
    }

    /** Everything known about the playing stream, for the player's info sheet. */
    fun streamDetails(): StreamDetails? {
        val track = _currentTrack.value ?: return null
        val s = settings.settings.value
        return StreamDetails(
            track = track,
            stream = store.cachedStream(track.id),
            format = effects.format.value,
            loudnessLufs = effects.loudness(),
            normalization = s.audioNormalization,
            eqProfile = s.eqProfileName.ifBlank { null },
        )
    }

    private var artworkFor: String? = null

    /**
     * YouTube songs arrive with a video frame as their cover. Look up the real album cover for
     * the playing song and swap it in everywhere: the player, the queue and the notification
     * (replacing the media item with the same URI only updates its metadata; playback goes on).
     */
    private fun upgradeArtwork() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId ?: return
        if (artworkFor == id) return
        artworkFor = id
        val track = store.track(id) ?: return
        if (!artwork.needsLookup(track)) return
        scope.launch {
            val url = artwork.resolve(track) ?: return@launch
            if (url == track.thumbnailUrl) return@launch
            val better = track.copy(thumbnailUrl = url)
            store.remember(better)
            val cc = controller ?: return@launch
            val index = (0 until cc.mediaItemCount).firstOrNull { cc.getMediaItemAt(it).mediaId == id }
            if (index != null) cc.replaceMediaItem(index, mediaItem(better))
            if (_currentTrack.value?.id == id) _currentTrack.value = better
            _queueFlow.value = _queueFlow.value.map { if (it.id == id) better else it }
        }
    }

    /**
     * Replace the queue and start playing at [startIndex]. With [radio] the queue is extended
     * with recommendations right away (YouTube Music behaviour when you tap a single song).
     */
    fun setQueue(tracks: List<Track>, startIndex: Int = 0, radio: Boolean = false) {
        if (tracks.isEmpty()) return
        val start = startIndex.coerceIn(0, tracks.lastIndex)
        tracks.forEach(store::remember)
        radioMode = radio
        radioJob?.cancel(); _loadingMore.value = false
        radioExhaustedFor = null
        consecutiveFailures = 0
        // Show the new song instantly; the player confirms it on the next transition.
        _currentTrack.value = tracks[start]
        _currentIndex.value = start
        withController { c ->
            c.setMediaItems(tracks.map(::mediaItem), start, 0L)
            c.prepare()
            c.play()
            prefetchNext()
        }
    }

    private var prefetchJob: Job? = null

    /**
     * Look up the next song's stream now, while this one plays, so the player never waits on a
     * provider at the song boundary (YouTube lookups alone can take a second or two).
     */
    private fun prefetchNext() {
        val c = controller ?: return
        val index = c.nextMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val id = c.getMediaItemAt(index).mediaId
        val track = store.track(id) ?: return
        if (store.cachedStream(id) != null) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            if (runCatching { repository.localPath(id) }.getOrNull() != null) return@launch
            runCatching { repository.resolveStream(track, effects.streamQuality()) }
                .onSuccess { store.putStream(id, it) }
        }
    }

    /** Start a radio from one song: it plays, then endless songs with the same vibe. */
    fun startRadio(track: Track) = setQueue(listOf(track), 0, radio = true)

    /** Insert [track] right after the current song. */
    fun playNext(track: Track) {
        store.remember(track)
        withController { c ->
            if (c.mediaItemCount == 0) setQueue(listOf(track)) else {
                c.addMediaItem(c.currentMediaItemIndex + 1, mediaItem(track))
                prefetchNext()
            }
        }
    }

    /** Append [track] to the end of the queue. */
    fun addToQueue(track: Track) {
        store.remember(track)
        withController { c ->
            if (c.mediaItemCount == 0) setQueue(listOf(track)) else c.addMediaItem(mediaItem(track))
        }
    }

    /** Jump to a specific queue position (e.g. tapped in the queue sheet). */
    fun jumpTo(targetIndex: Int) = withController { c ->
        if (targetIndex in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(targetIndex)
            c.prepare(); c.play()
        }
    }

    /** Convenience: play a single track as a one-item queue. */
    fun play(track: Track) = setQueue(listOf(track), 0)

    fun next() = withController { c ->
        if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.prepare(); c.play() }
    }

    /** Restarts the song if past the first 3 s, else goes back (Media3 built-in behaviour). */
    fun previous() = withController { c -> c.seekToPrevious() }

    fun togglePlayPause() = withController { c ->
        when {
            c.isPlaying -> c.pause()
            c.playbackState == Player.STATE_IDLE -> { c.prepare(); c.play() }
            c.playbackState == Player.STATE_ENDED -> { c.seekToDefaultPosition(); c.play() }
            else -> c.play()
        }
    }

    fun setPreferredQuality(quality: AudioQuality) {
        _preferredQuality.value = quality
        store.preferredQuality = quality
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _positionMs.value = ms // reflect immediately even while paused (no polling then)
    }

    /** Cycle repeat: off -> all -> one -> off. */
    fun cycleRepeatMode() {
        val next = (_repeatMode.value + 1) % 3
        _repeatMode.value = next
        withController {
            it.repeatMode = when (next) {
                1 -> Player.REPEAT_MODE_ALL
                2 -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
        if (next == 0) maybeExtendQueue()
    }

    /** Sleep timer "end of this song" mode: pause when the current song finishes. */
    private var stopAtEndOfSong = false

    /**
     * Sleep timer. [minutes] > 0: music fades out gently over the last 30 s, then pauses.
     * [SLEEP_END_OF_SONG]: pause when the current song ends. 0: cancel.
     */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        effects.sleepGain = 1f
        stopAtEndOfSong = false
        when {
            minutes == 0 -> _sleepTimerEndMs.value = null
            minutes == SLEEP_END_OF_SONG -> {
                stopAtEndOfSong = true
                val c = controller
                val left = if (c != null && c.duration != C.TIME_UNSET) c.duration - c.currentPosition else 0L
                _sleepTimerEndMs.value = System.currentTimeMillis() + left.coerceAtLeast(0L)
            }
            else -> {
                val total = minutes * 60_000L
                _sleepTimerEndMs.value = System.currentTimeMillis() + total
                sleepJob = scope.launch {
                    val fade = minOf(SLEEP_FADE_MS, total)
                    delay(total - fade)
                    val steps = 60
                    for (i in 1..steps) {
                        effects.sleepGain = 1f - i.toFloat() / steps
                        delay(fade / steps)
                    }
                    controller?.pause()
                    delay(600) // let the pause land before restoring the level for next time
                    effects.sleepGain = 1f
                    _sleepTimerEndMs.value = null
                }
            }
        }
    }

    // --- radio --------------------------------------------------------------------

    private fun addSkippedArtist(key: String) {
        if (key.isEmpty()) return
        skippedArtists.remove(key); skippedArtists.add(key)
        while (skippedArtists.size > 20) skippedArtists.remove(skippedArtists.first())
    }

    /** Top the queue up with recommendations once 2 or fewer songs are left. */
    private fun maybeExtendQueue() {
        val c = controller ?: return
        if (c.mediaItemCount == 0 || c.repeatMode != Player.REPEAT_MODE_OFF) return
        val remaining = c.mediaItemCount - 1 - c.currentMediaItemIndex
        if (remaining > 2) return
        if (!radioMode && !settings.settings.value.autoLoadMore) return
        if (radioJob?.isActive == true) return
        val seed = c.currentMediaItem?.mediaId?.let(store::track) ?: return
        if (radioExhaustedFor == seed.id) return

        radioJob = scope.launch {
            _loadingMore.value = true
            try {
                val session = Recommender.Session(
                    queued = _queueFlow.value,
                    played = sessionPlayed.toList(),
                    skippedArtists = skippedArtists.toSet(),
                )
                val more = runCatching { recommender.radioFor(seed, session) }.getOrDefault(emptyList())
                if (more.isEmpty()) { radioExhaustedFor = seed.id; return@launch }
                more.forEach(store::remember)
                val ctl = controller ?: return@launch
                val wasEnded = ctl.playbackState == Player.STATE_ENDED
                val oldCount = ctl.mediaItemCount
                ctl.addMediaItems(more.map(::mediaItem))
                prefetchNext()
                if (wasEnded) { ctl.seekToDefaultPosition(oldCount); ctl.prepare(); ctl.play() }
            } finally {
                _loadingMore.value = false
            }
        }
    }

    /**
     * Handle a track that couldn't be resolved or played. Skips forward only while under the
     * consecutive-failure cap, so a dead provider can't race through the whole queue silently.
     */
    private fun onTrackFailed(message: String) {
        consecutiveFailures++
        val c = controller ?: return
        if (consecutiveFailures < maxConsecutiveFailures && c.hasNextMediaItem()) {
            _errors.tryEmit("$message. Skipped to the next song.")
            c.seekToNextMediaItem(); c.prepare(); c.play()
        } else {
            _errors.tryEmit("$message. Check your connection or try another song.")
            // Give up gracefully; keep the current track shown, stop churning.
            consecutiveFailures = 0
            c.pause()
        }
    }

    private fun mediaItem(track: Track): MediaItem =
        MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(PlaybackQueueStore.uriFor(track.id))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artistName)
                    .setAlbumTitle(track.albumTitle)
                    .setArtworkUri((artwork.cached(track) ?: artwork.instantFallback(track))?.let(android.net.Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build()
            )
            .build()

    companion object {
        /** Pass to [setSleepTimer] to stop at the end of the current song. */
        const val SLEEP_END_OF_SONG = -1
        private const val SLEEP_FADE_MS = 30_000L
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }
}

data class StreamDetails(
    val track: Track,
    val stream: com.tunedplus.music.core.model.StreamInfo?,
    val format: AudioFormatInfo?,
    val loudnessLufs: Double?,
    val normalization: Boolean,
    val eqProfile: String?,
)
