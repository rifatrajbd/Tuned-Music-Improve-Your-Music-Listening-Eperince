package com.tunedplus.music.core.source

import android.util.Log
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.HomeSection
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.StreamInfo
import com.tunedplus.music.core.model.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fans work out across all registered [MusicSource]s and, critically, provides FAILOVER:
 * if the source that owns a track can't produce a stream (its "trick" broke, token expired,
 * rate-limited), Tuned silently re-resolves the same song from another source so playback
 * never dies. This is what keeps the app alive when a private API changes upstream.
 */
@Singleton
class SourceResolver @Inject constructor(
    private val sources: Set<@JvmSuppressWildcards MusicSource>,
    private val settings: com.tunedplus.music.data.settings.SettingsStore,
) {
    private val active: List<MusicSource>
        get() = sources.filter { it.enabled }.sortedByDescending { it.priority }

    /** Unified search: query every enabled source in parallel and merge, de-duplicated. */
    suspend fun searchAll(query: String): SearchResults = coroutineScope {
        val results = active.map { source ->
            async {
                try {
                    source.search(query)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "search failed on ${source.type}: ${e.message}")
                    SearchResults()
                }
            }
        }.awaitAll()

        val hideExplicit = settings.settings.value.hideExplicit
        SearchResults(
            tracks = results.flatMap { it.tracks }
                .let { if (hideExplicit) it.filterNot { t -> t.explicit } else it }
                .dedupTracks(),
            albums = results.flatMap { it.albums },
            artists = results.flatMap { it.artists },
        )
    }

    /** Aggregate Home rows from every enabled source (highest-priority source first). */
    suspend fun homeFeed(): List<HomeSection> = coroutineScope {
        active.map { source ->
            async { runCatching { source.getHome() }.getOrDefault(emptyList()) }
        }.awaitAll().flatten()
    }

    /**
     * Resolve a stream for [track], starting with the owning source, then failing over to any
     * other enabled source that can match the same song (by title + artist).
     */
    suspend fun resolveStream(track: Track, preferred: AudioQuality): StreamInfo {
        val ordered = buildList {
            active.firstOrNull { it.type == track.source }?.let { add(it) }
            addAll(active.filter { it.type != track.source })
        }

        var lastError: Throwable? = null
        for (source in ordered) {
            val candidate = if (source.type == track.source) track else source.rematch(track) ?: continue
            val result = runCatching { source.getStream(candidate, preferred) }
            result.onSuccess { return it }
            result.onFailure {
                lastError = it
                Log.w(TAG, "stream failed on ${source.type}, failing over: ${it.message}")
            }
        }
        throw IllegalStateException("No source could stream '${track.title}'", lastError)
    }

    /**
     * Related songs for radio/autoplay. Asks the track's own source first, then any other
     * source that supports recommendations (YouTube preferred — its Mix is the same engine
     * YouTube Music's radio uses), matching the song there by title + artist.
     */
    suspend fun related(track: Track): List<Track> {
        val providers = active.filter { it.supportsRelated }
            .sortedByDescending { if (it.type == track.source) 2 else if (it.type == SourceType.YOUTUBE_MUSIC) 1 else 0 }
        for (source in providers) {
            val candidate = if (source.type == track.source) track else source.rematch(track) ?: continue
            val items = runCatching { source.related(candidate) }
                .onFailure { Log.w(TAG, "related failed on ${source.type}: ${it.message}") }
                .getOrDefault(emptyList())
            if (items.size >= 5) {
                return if (settings.settings.value.hideExplicit) items.filterNot { it.explicit } else items
            }
        }
        return emptyList()
    }

    /** Find the equivalent of [track] on another source by searching for title + artist. */
    private suspend fun MusicSource.rematch(track: Track): Track? = runCatching {
        search("${track.title} ${track.artistName}").tracks.firstOrNull()
    }.getOrNull()

    private fun List<Track>.dedupTracks(): List<Track> {
        val seen = HashSet<String>()
        return filter { seen.add("${it.title.lowercase()}|${it.artistName.lowercase()}") }
    }

    companion object {
        private const val TAG = "SourceResolver"
        val PRIORITY_DEFAULTS = mapOf(
            SourceType.QOBUZ to 100,        // highest fidelity first
            SourceType.TIDAL to 90,
            SourceType.AMAZON_MUSIC to 80,
            SourceType.APPLE_MUSIC to 70,
            SourceType.YOUTUBE_MUSIC to 60, // widest catalog, lower quality
            SourceType.JIOSAAVN to 50,      // reliable DRM-free fallback
            SourceType.LOCAL to 40,
            SourceType.SPOTIFY to 30,       // metadata/home only; playback fails over
        )
    }
}
