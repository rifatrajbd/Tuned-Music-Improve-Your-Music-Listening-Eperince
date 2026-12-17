package com.tunedplus.music.playback

import android.net.Uri
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.StreamInfo
import com.tunedplus.music.core.model.Track
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared between the app-side [PlayerConnection] and [PlaybackService] (same process).
 *
 * The player's queue holds placeholder `tuned://track?id=…` URIs plus full metadata, so the
 * notification / lock screen / Bluetooth always show the right song and their next/previous
 * buttons work. The real stream URL is resolved by the service only when ExoPlayer opens the
 * item; this store maps the id back to its [Track] and briefly caches resolved streams.
 */
@Singleton
class PlaybackQueueStore @Inject constructor() {
    private val tracks = ConcurrentHashMap<String, Track>()
    private val streams = ConcurrentHashMap<String, Pair<StreamInfo, Long>>()

    @Volatile var preferredQuality: AudioQuality = AudioQuality.LOSSLESS

    fun remember(track: Track) { tracks[track.id] = track }
    fun track(id: String): Track? = tracks[id]

    /** Stream URLs (YouTube especially) expire, so cached ones are only reused for a while. */
    fun cachedStream(id: String): StreamInfo? =
        streams[id]?.takeIf { System.currentTimeMillis() - it.second < STREAM_TTL_MS }?.first

    fun putStream(id: String, stream: StreamInfo) { streams[id] = stream to System.currentTimeMillis() }
    fun invalidate(id: String) { streams.remove(id) }

    companion object {
        const val SCHEME = "tuned"
        private const val STREAM_TTL_MS = 60 * 60 * 1000L

        fun uriFor(id: String): Uri =
            Uri.Builder().scheme(SCHEME).authority("track").appendQueryParameter("id", id).build()

        fun idFrom(uri: Uri): String? =
            if (uri.scheme == SCHEME) uri.getQueryParameter("id") else null
    }
}
