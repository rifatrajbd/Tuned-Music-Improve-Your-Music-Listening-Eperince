package com.tunedplus.music.core.source

import android.util.Log
import com.tunedplus.music.core.model.Album
import com.tunedplus.music.core.model.Artist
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

    suspend fun searchAlbums(query: String): List<Album> =
        fromAll("albums") { it.searchAlbums(query) }
            .distinctBy { it.id } // ids are list keys in the UI
            .distinctBy { "${it.title.lowercase()}|${it.artistName.lowercase()}" }

    suspend fun findArtists(query: String): List<Artist> =
        fromAll("artists") { it.findArtists(query) }.distinctBy { it.name.lowercase() }

    suspend fun albumTracks(albumId: String): List<Track> {
        val tracks = fromAll("album tracks") { it.albumTracks(albumId) }
        return if (settings.settings.value.hideExplicit) tracks.filterNot { it.explicit } else tracks
    }

    /** Ask every enabled source in parallel; one that fails just adds nothing. */
    private suspend fun <T> fromAll(what: String, ask: suspend (MusicSource) -> List<T>): List<T> = coroutineScope {
        active.map { source ->
            async {
                try {
                    ask(source)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "$what failed on ${source.type}: ${e.message}")
                    emptyList()
                }
            }
        }.awaitAll().flatten()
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
            // A YouTube song (a search hit, or one the radio added) at HD or better: play the
            // studio recording from JioSaavn (320 kbps) when it has the same song, YouTube after.
            if (track.source == SourceType.YOUTUBE_MUSIC &&
                preferred.approxBitrateKbps >= AudioQuality.HIGH.approxBitrateKbps
            ) {
                active.firstOrNull { it.type == SourceType.JIOSAAVN }?.let { add(it) }
            }
            active.firstOrNull { it.type == track.source }?.let { if (it !in this) add(it) }
            addAll(active.filter { it !in this })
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

    /**
     * Find the equivalent of [track] on another source by searching for title + artist.
     *
     * The top search hit is often not the song itself but a re-upload of it: "sped up",
     * "nightcore", "slowed + reverb", "8D", a cover. Playing one of those makes the song run
     * fast or sound wrong, so those are skipped unless the original is one, and a candidate whose
     * length is clearly off (a sped-up copy is 10–30% shorter) is rejected. Among the rest the
     * closest length and a matching artist win.
     */
    private suspend fun MusicSource.rematch(track: Track): Track? = runCatching {
        // YouTube titles are "Artist - Song (Official Video)": search for the song itself.
        val (title, artist) = if (track.source == SourceType.YOUTUBE_MUSIC) {
            com.tunedplus.music.data.artwork.ArtworkResolver.cleanYouTubeTitle(track.title, track.artistName)
        } else track.title to track.artistName
        val original = track.copy(title = title, artistName = artist)
        val hits = search("$title $artist").tracks.take(10)
        // A music video runs longer than the song (intro, skits), so allow a much shorter match.
        pickMatch(original, hits, shorterAllowed = if (track.source == SourceType.YOUTUBE_MUSIC) 0.3 else 0.08)
    }.getOrNull()

    private fun List<Track>.dedupTracks(): List<Track> {
        val seen = HashSet<String>()
        return filter { seen.add("${it.title.lowercase()}|${it.artistName.lowercase()}") }
    }

    companion object {
        private const val TAG = "SourceResolver"

        /** Re-uploads that change the speed, pitch or performance of a song. */
        private val ALTERED = listOf(
            "sped up", "speed up", "spedup", "nightcore", "slowed", "reverb", "8d", "bass boosted",
            "daycore", "pitched", "chipmunk", "1.25x", "1.5x", "x1.25", "x1.5",
            "remix", "cover", "karaoke", "instrumental", "lofi", "lo-fi", "live", "acoustic",
            "mashup", "tiktok version", "extended", "loop",
        ).map { Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""") }

        private fun altered(text: String) = ALTERED.filter { it.containsMatchIn(text) }.map { it.pattern }.toSet()

        private fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 }.toSet()

        /** The best stand-in for [original] among [hits], or null if none is the same recording. */
        internal fun pickMatch(original: Track, hits: List<Track>, shorterAllowed: Double = 0.08): Track? {
            val wanted = altered("${original.title} ${original.albumTitle.orEmpty()}".lowercase())
            val titleWords = words(original.title)
            val artistWords = words(original.artistName)

            return hits.mapIndexedNotNull { index, hit ->
                // A variant the original isn't (e.g. "sped up" when the original is the plain song).
                if ((altered("${hit.title} ${hit.albumTitle.orEmpty()}".lowercase()) - wanted).isNotEmpty()) {
                    return@mapIndexedNotNull null
                }
                var score = -index * 0.2
                if (original.durationMs > 0 && hit.durationMs > 0) {
                    val shorter = original.durationMs - hit.durationMs
                    // Clearly shorter: a sped-up copy or a cut. (Music videos run longer, with
                    // intros and outros, so a longer match only scores lower.)
                    if (shorter > 10_000 && shorter > original.durationMs * shorterAllowed) return@mapIndexedNotNull null
                    val diff = kotlin.math.abs(shorter)
                    score += when {
                        diff <= 3_000 -> 3.0
                        diff <= 8_000 -> 1.5
                        diff <= 45_000 -> 0.0
                        else -> -2.0
                    }
                }
                val hitWords = words("${hit.title} ${hit.artistName}")
                // Most of the song's title has to be there: never swap in a different song.
                val coverage = if (titleWords.isEmpty()) 1.0 else titleWords.count { it in hitWords }.toDouble() / titleWords.size
                if (coverage < 0.6) return@mapIndexedNotNull null
                if (artistWords.isNotEmpty() && artistWords.any { it in hitWords }) score += 2.0
                score += 2.0 * coverage
                hit to score
            }.maxByOrNull { it.second }?.first
        }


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
