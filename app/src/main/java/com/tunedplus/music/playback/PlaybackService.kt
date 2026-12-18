package com.tunedplus.music.playback

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import com.tunedplus.music.playback.audio.EqProfile
import com.tunedplus.music.playback.audio.TunedAudioProcessor
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Background playback via Media3.
 *
 * Listening-experience pieces living here:
 *  - **No gaps**: a larger read-ahead buffer plus playlist preloading, so the next song is
 *    already resolved and buffered when the current one ends.
 *  - **Even volume + headphone EQ + limiter**: [TunedAudioProcessor] inside the audio sink.
 *  - **Smooth transitions**: short fades on pause/play (from any controller: app, notification,
 *    headset), optional fade-out/fade-in between songs (skipped inside an album, which stays
 *    gapless), and the sleep timer's slow fade.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject lateinit var okHttpClient: OkHttpClient
    @Inject lateinit var cache: SimpleCache
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var repository: MusicRepository
    @Inject lateinit var queueStore: PlaybackQueueStore
    @Inject lateinit var effects: PlaybackEffects
    @Inject lateinit var dataSources: MediaDataSources
    @Inject lateinit var autoLibrary: AutoLibrary

    private var mediaSession: MediaLibrarySession? = null
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val processor = TunedAudioProcessor()

    /** Measured loudness per track id, so a replay starts at the right level immediately. */
    private val loudness = object : LinkedHashMap<String, Double>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Double>?) = size > 2000
    }

    override fun onCreate() {
        super.onCreate()

        // Shared with the offline cacher: tuned:// URIs, resolved lazily, cached by song id.
        val cacheReadWrite = dataSources.cacheFactory

        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(processor))
                .build()
        }

        // Read further ahead than the default (50 s): the rest of the song is fetched early, so
        // the player moves on to buffering the next one well before the current one ends.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 180_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .build()

        val exo = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cacheReadWrite))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Keep the CPU and Wi-Fi awake while streaming with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        // Preload the next queue item (stream lookup + first seconds) while this one plays.
        exo.setPreloadConfiguration(ExoPlayer.PreloadConfiguration(/* targetPreloadDurationUs = */ 10_000_000L))

        val f = Fades(exo); fades = f
        exo.addListener(f)

        // Publish the decoded format for the player's stream-info sheet.
        effects.loudness = { processor.measuredLufs }
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                fun Int.known() = takeIf { it != androidx.media3.common.Format.NO_VALUE && it > 0 }
                val bits = when (format.pcmEncoding) {
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                    C.ENCODING_PCM_8BIT -> 8
                    else -> null
                }
                effects.format.value = com.tunedplus.music.playback.AudioFormatInfo(
                    mimeType = format.sampleMimeType,
                    codecs = format.codecs,
                    sampleRateHz = format.sampleRate.known(),
                    channels = format.channelCount.known(),
                    bitrateKbps = (format.averageBitrate.known() ?: format.bitrate.known())?.div(1000),
                    bitDepth = bits,
                    decoderName = effects.format.value?.decoderName,
                )
            }

            override fun onAudioDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                effects.format.value = effects.format.value?.copy(decoderName = decoderName)
                    ?: com.tunedplus.music.playback.AudioFormatInfo(null, null, null, null, null, null, decoderName)
            }
        })

        scope.launch {
            var lastEq: String? = null
            settings.settings.collect { s ->
                exo.skipSilenceEnabled = s.skipSilence
                processor.normalizationEnabled = s.audioNormalization
                if (s.eqProfileText != lastEq) {
                    lastEq = s.eqProfileText
                    processor.setEq(EqProfile.parse(s.eqProfileText))
                }
                fades?.crossfadeMs = s.crossfadeSec * 1000L
            }
        }

        // Tapping the media notification opens the app (session activity -> MainActivity).
        val openApp = android.app.PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, com.tunedplus.music.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )

        player = exo
        // A library session: the app's own controller plus Android Auto's browse tree.
        val sessionPlayer = FadingPlayer(exo)
        mediaSession = MediaLibrarySession.Builder(this, sessionPlayer, autoLibrary)
            .setSessionActivity(openApp)
            .build()

        // Home screen widget: follows the song and play state.
        com.tunedplus.music.widget.TunedWidget.player = sessionPlayer
        exo.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                effects.busy.value = player.playWhenReady && player.playbackState != Player.STATE_IDLE &&
                    player.playbackState != Player.STATE_ENDED
                if (events.containsAny(
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                    )
                ) updateWidget()
            }
        })
        updateWidget()
    }

    private var widgetArtUri: android.net.Uri? = null
    private var widgetArt: android.graphics.Bitmap? = null

    private fun updateWidget() {
        val exo = player ?: return
        val md = exo.mediaMetadata
        fun push() = com.tunedplus.music.widget.TunedWidget.update(
            this,
            com.tunedplus.music.widget.TunedWidget.State(
                title = md.title?.toString() ?: exo.currentMediaItem?.mediaMetadata?.title?.toString(),
                artist = md.artist?.toString(),
                art = widgetArt,
                isPlaying = exo.isPlaying,
            ),
        )
        val uri = md.artworkUri
        if (uri != widgetArtUri) {
            widgetArtUri = uri
            widgetArt = null
            if (uri != null) scope.launch {
                val result = coil.Coil.imageLoader(this@PlaybackService).execute(
                    coil.request.ImageRequest.Builder(this@PlaybackService).data(uri).size(256).allowHardware(false).build()
                )
                val bmp = ((result as? coil.request.SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                if (bmp != null && uri == widgetArtUri) {
                    widgetArt = com.tunedplus.music.widget.TunedWidget.roundedCover(bmp)
                    updateWidget()
                }
            }
        }
        push()
    }

    /** Runs on ExoPlayer's loading thread, so blocking here is fine. */
    // ---- fades ---------------------------------------------------------------------------------

    private var fades: Fades? = null

    /**
     * Owns the player volume: `userGain` (pause/play fades) × `transitionGain` (between songs)
     * × the sleep timer's gain. Also tells the audio processor when a new song starts.
     */
    private inner class Fades(private val exo: ExoPlayer) : Player.Listener {
        var crossfadeMs = 0L
        var userGain = 1f
        private var transitionGain = 1f
        private var animator: ValueAnimator? = null
        private var fadeInArmed = false
        private var fadedOut = false
        private val handler = Handler(Looper.getMainLooper())
        private val tick = object : Runnable {
            override fun run() {
                update()
                if (exo.isPlaying) handler.postDelayed(this, 50)
            }
        }

        fun apply() { exo.volume = (userGain * transitionGain * effects.sleepGain).coerceIn(0f, 1f) }

        fun animateUser(to: Float, durationMs: Long, end: (() -> Unit)? = null) {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(userGain, to).apply {
                duration = durationMs
                addUpdateListener { userGain = it.animatedValue as Float; apply() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        if (!cancelled) end?.invoke()
                    }
                })
                start()
            }
        }

        fun cancelUser() { animator?.cancel(); animator = null }

        /** Fade out over the last [crossfadeMs] of a song, fade the next one in. */
        private fun update() {
            val cf = crossfadeMs
            var g = 1f
            if (cf > 0) {
                val dur = exo.duration
                val pos = exo.currentPosition
                if (dur != C.TIME_UNSET && dur > cf * 2 && exo.hasNextMediaItem() &&
                    exo.repeatMode != Player.REPEAT_MODE_ONE && !nextIsSameAlbum()
                ) {
                    val left = dur - pos
                    if (left < cf) { g = min(g, curve(left.toFloat() / cf)); fadedOut = true }
                }
                if (fadeInArmed) {
                    val fadeIn = min(cf / 2, 3_000L).coerceAtLeast(1L)
                    if (pos < fadeIn) g = min(g, curve(pos.toFloat() / fadeIn)) else fadeInArmed = false
                }
            }
            transitionGain = g
            apply()
        }

        private fun nextIsSameAlbum(): Boolean {
            val next = exo.nextMediaItemIndex
            if (next == C.INDEX_UNSET) return false
            val a = exo.currentMediaItem?.mediaMetadata?.albumTitle?.toString()
            val b = exo.getMediaItemAt(next).mediaMetadata.albumTitle?.toString()
            return !a.isNullOrBlank() && a == b
        }

        private fun curve(r: Float) = sin(r.coerceIn(0f, 1f) * PI / 2).toFloat()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(tick)
            if (isPlaying) {
                // Safety net: never stay silent after a fade-out if playback resumed some other way.
                if (userGain < 1f && animator?.isRunning != true) animateUser(1f, 250)
                handler.post(tick)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            fadeInArmed = crossfadeMs > 0 && fadedOut && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            fadedOut = false
            if (!fadeInArmed) { transitionGain = 1f; apply() }

            // Loudness: remember the finished song's level; start the new one at its known level.
            previousId?.let { id -> processor.measuredLufs?.let { loudness[id] = it } }
            previousId = mediaItem?.mediaId
            processor.startTrack(mediaItem?.mediaId?.let { loudness[it] })
        }

        private var previousId: String? = null

        fun release() { handler.removeCallbacksAndMessages(null); cancelUser() }
    }

    /**
     * What the media session controls. Pause and play get a short fade, from every controller
     * (the app, the notification, headset and Bluetooth buttons alike).
     */
    private inner class FadingPlayer(private val exo: ExoPlayer) : ForwardingPlayer(exo) {
        private fun fadeEnabled() = settings.settings.value.fadeOnPause

        override fun play() {
            val f = fades
            if (f == null || !fadeEnabled() || exo.isPlaying) {
                f?.cancelUser(); f?.userGain = 1f; f?.apply()
                super.play(); return
            }
            f.cancelUser()
            f.userGain = 0f; f.apply()
            super.play()
            f.animateUser(1f, 350)
        }

        override fun pause() {
            val f = fades
            if (f == null || !fadeEnabled() || !exo.isPlaying) {
                f?.cancelUser(); super.pause(); f?.userGain = 1f; f?.apply(); return
            }
            f.animateUser(0f, 220) { super.pause() }
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady) play() else pause()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // "Stop music on task clear" — stop and tear down when the app is swiped away.
        if (settings.settings.value.stopOnTaskClear) {
            player?.pause()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        com.tunedplus.music.widget.TunedWidget.reset(this)
        fades?.release()
        scope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }
}
