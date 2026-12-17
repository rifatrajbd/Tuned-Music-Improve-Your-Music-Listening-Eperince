package com.tunedplus.music.data.home

import android.content.Context
import android.util.Log
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.HomeSection
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.source.SourceResolver
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import com.tunedplus.music.data.source.LocalMusicSource
import com.tunedplus.music.playback.Recommender
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Builds the Home feed, YouTube-Music style: personal rows first (listen again, a radio from
 * what you just played, your artists), then the providers' trending / new rows.
 *
 * Why it's built this way:
 *  - **Instant start**: the last feed is cached on disk and shown immediately; a fresh one is
 *    fetched in the background and swapped in when done (at most every [STALE_MS]).
 *  - **Progressive first load**: with no cache, rows appear as each one arrives instead of the
 *    whole page waiting for the slowest source.
 *  - **Bounded**: every row has a timeout, so one slow provider can't hold up the page.
 *  - **Clean rows**: songs never repeat across rows, non-songs (compilations, reactions, hour-long
 *    loops) are dropped, and thin rows are hidden.
 */
@Singleton
class HomeFeedRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: MusicRepository,
    private val resolver: SourceResolver,
    private val settings: SettingsStore,
    private val local: LocalMusicSource,
) {
    private val cacheFile = File(context.filesDir, "home_feed.json")
    private val mutex = Mutex()

    /** null = nothing to show yet (first ever load still running). */
    private val _sections = MutableStateFlow<List<HomeSection>?>(null)
    val sections: StateFlow<List<HomeSection>?> = _sections.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var lastFetchMs = 0L

    /**
     * Show the cache (if any), then refresh when it's stale or [force]d (pull-to-refresh).
     * A forced refresh also reshuffles which artists and seeds the personal rows use.
     */
    suspend fun load(force: Boolean = false): Unit = mutex.withLock {
        if (_sections.value == null) {
            readCache()?.let { _sections.value = it }
        }
        val fresh = System.currentTimeMillis() - lastFetchMs < STALE_MS
        if (!force && fresh && !_sections.value.isNullOrEmpty()) return@withLock

        _loading.value = true
        try {
            val hadContent = !_sections.value.isNullOrEmpty()
            val built = build(
                random = if (force) Random(System.nanoTime()) else Random(dayIndex()),
                // Stream rows in only when the screen is empty; otherwise swap once at the end
                // so the page doesn't reshuffle under the user's thumb.
                onProgress = { partial -> if (!hadContent && partial.isNotEmpty()) _sections.value = partial },
            )
            if (built.isNotEmpty() || !hadContent) _sections.value = built
            if (built.isNotEmpty()) {
                lastFetchMs = System.currentTimeMillis()
                writeCache(built)
            }
        } finally {
            _loading.value = false
        }
    }

    private suspend fun build(random: Random, onProgress: (List<HomeSection>) -> Unit): List<HomeSection> = coroutineScope {
        local.ensureScanned()

        val recent = runCatching { repository.recentlyPlayed.first() }.getOrDefault(emptyList())
        val liked = runCatching { repository.likedSongs.first() }.getOrDefault(emptyList())
        val topArtists = runCatching { repository.topArtists.first().map { it.artistName } }.getOrDefault(emptyList())
        val picked = settings.settings.value.favoriteGenres.toList() // artists chosen at setup

        // Each slot is one row, in display order. Slots fill in parallel.
        val slots = mutableListOf<suspend () -> List<HomeSection>>()

        // 1. Listen again — instant, from history.
        if (recent.size >= MIN_ROW) slots.add { listOf(HomeSection("Listen again", recent.take(ROW))) }

        // 2. Radio from something you played recently (or liked).
        val seed = (recent.take(5) + liked.take(5)).shuffled(random).firstOrNull()
        if (seed != null) slots.add {
            val radio = resolver.related(seed).filter { Recommender.isMusic(it) }
            listOf(HomeSection("Because you listened to ${seed.title}", radio.take(ROW)))
        }

        // 3. Your artists: mix of setup picks and most-played, rotated daily.
        val artists = (topArtists.take(4) + picked.shuffled(random))
            .distinctBy { Recommender.artistKey(it) }
            .filter { it.isNotBlank() }
            .take(3)
        artists.forEach { artist -> slots.add { listOfNotNull(artistRow(artist)) } }

        // 4. From your likes.
        if (liked.size >= MIN_ROW) slots.add { listOf(HomeSection("From your liked songs", liked.shuffled(random).take(ROW))) }

        // 5. Providers' own rows (trending, new releases, on this device…).
        slots.add { repository.homeFeed() }

        // 6. Brand-new users with no picks and no history: a few broad starters.
        if (recent.isEmpty() && liked.isEmpty() && picked.isEmpty()) {
            listOf("Today's hits" to "top hits this week", "Feel good" to "feel good songs")
                .forEach { (title, q) -> slots.add { listOfNotNull(searchRow(title, q)) } }
        }

        val results = arrayOfNulls<List<HomeSection>>(slots.size)
        val publishLock = Mutex()
        slots.mapIndexed { i, slot ->
            launch {
                val rows = withTimeoutOrNull(ROW_TIMEOUT_MS) {
                    runCatching { slot() }
                        .onFailure { Log.w(TAG, "home row failed: ${it.message}") }
                        .getOrNull()
                }.orEmpty()
                publishLock.withLock {
                    results[i] = rows
                    onProgress(assemble(results))
                }
            }
        }.forEach { it.join() }
        assemble(results)
    }

    /** Rows in slot order; each song appears once across the page; thin rows are dropped. */
    private fun assemble(results: Array<List<HomeSection>?>): List<HomeSection> {
        val seen = HashSet<String>()
        val out = mutableListOf<HomeSection>()
        val titles = HashSet<String>()
        results.forEach { rows ->
            rows?.forEach { section ->
                if (!titles.add(section.title)) return@forEach
                val tracks = section.tracks.filter { t ->
                    val key = Recommender.artistKey(t.artistName) + "|" + Recommender.songKey(t)
                    seen.add(key)
                }
                if (tracks.size >= MIN_ROW) out += HomeSection(section.title, tracks)
            }
        }
        return out
    }

    private suspend fun artistRow(artist: String): HomeSection? {
        val key = Recommender.artistKey(artist)
        if (key.isEmpty()) return null
        val tracks = repository.search(artist).tracks
            .filter { Recommender.isMusic(it) }
            // Keep only songs actually by this artist; plain search mixes in covers and others.
            .filter { t -> Recommender.artistKey(t.artistName).let { a -> a.isNotEmpty() && (a.contains(key) || key.contains(a)) } }
        return if (tracks.size >= MIN_ROW) HomeSection("More from $artist", tracks.take(ROW)) else null
    }

    private suspend fun searchRow(title: String, query: String): HomeSection? {
        val tracks = repository.search(query).tracks.filter { Recommender.isMusic(it) }
        return if (tracks.size >= MIN_ROW) HomeSection(title, tracks.take(ROW)) else null
    }

    private fun dayIndex(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

    // ---- disk cache (on-device songs are left out: they're rescanned each run) ----------------

    private suspend fun writeCache(sections: List<HomeSection>) = withContext(Dispatchers.IO) {
        runCatching {
            val arr = JSONArray()
            sections.forEach { s ->
                val tracks = s.tracks.filter { it.source != SourceType.LOCAL }
                if (tracks.size < MIN_ROW) return@forEach
                arr.put(JSONObject().put("title", s.title).put("tracks", JSONArray().apply { tracks.forEach { put(it.toJson()) } }))
            }
            cacheFile.writeText(arr.toString())
        }.onFailure { Log.w(TAG, "home cache write failed: ${it.message}") }
    }

    private suspend fun readCache(): List<HomeSection>? = withContext(Dispatchers.IO) {
        runCatching {
            if (!cacheFile.exists()) return@runCatching null
            val arr = JSONArray(cacheFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val t = o.getJSONArray("tracks")
                HomeSection(o.getString("title"), (0 until t.length()).mapNotNull { j -> t.getJSONObject(j).toTrack() })
            }.filter { it.tracks.isNotEmpty() }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun Track.toJson() = JSONObject()
        .put("id", id).put("sourceId", sourceId).put("source", source.name)
        .put("title", title).put("artist", artistName).put("album", albumTitle ?: "")
        .put("thumb", thumbnailUrl ?: "").put("duration", durationMs)
        .put("quality", maxQuality.name).put("explicit", explicit)

    private fun JSONObject.toTrack(): Track? = runCatching {
        Track(
            id = getString("id"),
            sourceId = getString("sourceId"),
            source = SourceType.valueOf(getString("source")),
            title = getString("title"),
            artistName = getString("artist"),
            albumTitle = optString("album").ifBlank { null },
            thumbnailUrl = optString("thumb").ifBlank { null },
            durationMs = optLong("duration"),
            maxQuality = runCatching { AudioQuality.valueOf(getString("quality")) }.getOrDefault(AudioQuality.HIGH),
            explicit = optBoolean("explicit"),
        )
    }.getOrNull()

    private companion object {
        const val TAG = "HomeFeed"
        const val ROW = 15
        const val MIN_ROW = 4
        const val ROW_TIMEOUT_MS = 15_000L
        const val STALE_MS = 30 * 60_000L
    }
}
