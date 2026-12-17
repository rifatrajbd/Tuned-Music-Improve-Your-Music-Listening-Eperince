package com.tunedplus.music.data.artwork

import android.content.Context
import android.util.Log
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.source.JioSaavnSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Replaces YouTube video thumbnails (letterboxed 4:3 frames with black bars, or random video
 * stills) with the song's real square album cover.
 *
 * Lookup order: the iTunes Search API (free, no key, worldwide catalog) → JioSaavn search →
 * a bar-free YouTube frame. A candidate is only used when its title and artist match the
 * song, so a wrong cover is never shown. Results are cached in memory and on disk.
 */
@Singleton
class ArtworkResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val jioSaavn: JioSaavnSource,
) {
    private val cacheFile by lazy { File(context.filesDir, "artwork_cache.json") }
    private val cache: ConcurrentHashMap<String, String> by lazy { load() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val lookups = Semaphore(3)
    private val diskLock = Any()

    /** iTunes allows roughly 20 searches a minute; stay under it and back off when refused. */
    private val itunesCalls = ArrayDeque<Long>()
    @Volatile private var itunesBlockedUntil = 0L

    /** True when [track]'s cover is a YouTube video frame that's worth replacing. */
    fun needsLookup(track: Track): Boolean = track.thumbnailUrl.isYouTubeFrame()

    /** The resolved cover if already known, else null. */
    fun cached(track: Track): String? = if (needsLookup(track)) cache[track.id] else null

    /** Shown at once while the lookup runs: the same video frame, without black bars. */
    fun instantFallback(track: Track): String? =
        track.thumbnailUrl?.let { url -> videoFrame(url)?.replace("hq720.jpg", "mqdefault.jpg") ?: url }

    /** The best cover for [track]; for non-YouTube covers this is just its own thumbnail. */
    suspend fun resolve(track: Track): String? {
        if (!needsLookup(track)) return track.thumbnailUrl
        cache[track.id]?.let { return it }
        val mutex = locks.getOrPut(track.id) { Mutex() }
        return mutex.withLock {
            cache[track.id]?.let { return@withLock it }
            val found = lookups.withPermit {
                withTimeoutOrNull(12_000) { withContext(Dispatchers.IO) { lookup(track) } }
            }
            if (found != null) {
                cache[track.id] = found
                save()
                found
            } else {
                // No confident match (often not a song): the sharpest bar-free video frame.
                // Kept in memory only, so a real cover is tried again next app start.
                val frame = withContext(Dispatchers.IO) { bestFrame(track) }
                if (frame != null) cache[track.id] = frame
                frame ?: instantFallback(track)
            }
        }
    }

    /**
     * The sharpest bar-free 16:9 frame the video has: maxresdefault or hq720 (1280×720), else
     * mqdefault (320×180), which every video has. Older videos often lack the large ones.
     */
    private fun bestFrame(track: Track): String? {
        val hq = track.thumbnailUrl?.let(::videoFrame) ?: return null
        for (name in listOf("maxresdefault.jpg", "hq720.jpg")) {
            val url = hq.replace("hq720.jpg", name)
            val ok = runCatching {
                client.newCall(Request.Builder().url(url).head().build()).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (ok) return url
        }
        return hq.replace("hq720.jpg", "mqdefault.jpg")
    }

    private suspend fun lookup(track: Track): String? {
        val (title, artist) = cleanYouTubeTitle(track.title, track.artistName)
        if (title.isBlank()) return null
        return runCatching { itunes(title, artist) }.onFailure { Log.w(TAG, "iTunes: ${it.message}") }.getOrNull()
            ?: runCatching { saavn(title, artist) }.onFailure { Log.w(TAG, "JioSaavn: ${it.message}") }.getOrNull()
    }

    private fun itunes(title: String, artist: String): String? {
        if (!takeItunesSlot()) return null
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "$artist $title".trim())
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "8")
            .build()
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (resp.code == 403 || resp.code == 429) {
                itunesBlockedUntil = System.currentTimeMillis() + 60_000
                return null
            }
            if (!resp.isSuccessful) return null
            val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return null
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                if (matches(title, artist, r.optString("trackName"), r.optString("artistName"))) {
                    val art = r.optString("artworkUrl100")
                    if (art.isBlank()) continue
                    // The 100 px URL scales on request; 600 px is plenty for the player.
                    return art.replace(Regex("""/\d+x\d+bb\."""), "/600x600bb.")
                }
            }
        }
        return null
    }

    private suspend fun saavn(title: String, artist: String): String? =
        jioSaavn.search("$title $artist".trim()).tracks
            .firstOrNull { matches(title, artist, it.title, it.artistName) }
            ?.thumbnailUrl

    private fun takeItunesSlot(): Boolean = synchronized(itunesCalls) {
        val now = System.currentTimeMillis()
        if (now < itunesBlockedUntil) return false
        while (itunesCalls.isNotEmpty() && now - itunesCalls.first() > 60_000) itunesCalls.removeFirst()
        if (itunesCalls.size >= 18) return false
        itunesCalls.addLast(now)
        true
    }

    private fun load(): ConcurrentHashMap<String, String> = ConcurrentHashMap<String, String>().apply {
        runCatching {
            if (cacheFile.exists()) {
                val json = JSONObject(cacheFile.readText())
                json.keys().forEach { k -> put(k, json.getString(k)) }
            }
        }
    }

    private fun save() = synchronized(diskLock) {
        runCatching { cacheFile.writeText(JSONObject(cache as Map<*, *>).toString()) }
    }

    companion object {
        private const val TAG = "ArtworkResolver"

        private fun String?.isYouTubeFrame(): Boolean =
            this != null && (contains("i.ytimg.com/vi") || contains("img.youtube.com/vi"))

        /**
         * The hq720 frame of the video in [url]. hqdefault / sddefault / default are 4:3 with
         * black bars around 16:9 videos; hq720 and mqdefault are 16:9 with none, so a square
         * crop shows only picture.
         */
        internal fun videoFrame(url: String): String? {
            val id = Regex("""(?:i\.ytimg\.com|img\.youtube\.com)/vi(?:_webp)?/([A-Za-z0-9_-]{6,})/""")
                .find(url)?.groupValues?.get(1) ?: return null
            return "https://i.ytimg.com/vi/$id/hq720.jpg"
        }

        private val noise = Regex(
            """\s*[(\[](?:[^)\]]*?(?:official|video|audio|lyric|lyrics|visuali[sz]er|mv|m/v|hd|4k|hq|remaster(?:ed)?|explicit|clean|full song|live)[^)\]]*)[)\]]""",
            RegexOption.IGNORE_CASE,
        )

        /** "Artist - Title (Official Video)" → ("Title", "Artist"); also drops "ft." parts. */
        internal fun cleanYouTubeTitle(rawTitle: String, uploader: String): Pair<String, String> {
            var title = noise.replace(rawTitle, "").trim()
            var artist = uploader.removeSuffix(" - Topic").removeSuffix("VEVO").trim()
            // Music videos are almost always titled "Artist - Title".
            val dash = Regex("""\s+[-–—|]\s+""").find(title)
            if (dash != null) {
                val left = title.substring(0, dash.range.first).trim()
                val right = title.substring(dash.range.last + 1).trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    artist = left
                    title = right
                }
            }
            title = title.replace(Regex("""\s*[(\[]?\b(?:ft|feat|featuring)\.?\s.*$""", RegexOption.IGNORE_CASE), "")
                .trim('"', '\'', ' ', '“', '”')
            return title to artist
        }

        internal fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+"""), "")
            .replace("&", " and ")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()

        /** Title must match (one containing the other); artists must share a word. */
        internal fun matches(title: String, artist: String, candTitle: String, candArtist: String): Boolean {
            val t = norm(title)
            val ct = norm(noise.replace(candTitle, ""))
            if (t.isBlank() || ct.isBlank()) return false
            val titleOk = t == ct || ct.startsWith(t) || t.startsWith(ct) || (t.length >= 6 && ct.contains(t))
            if (!titleOk) return false
            val a = norm(artist).split(' ').filter { it.length > 1 }.toSet()
            if (a.isEmpty()) return true
            val ca = norm(candArtist).split(' ').filter { it.length > 1 }.toSet()
            return a.any { it in ca }
        }
    }
}
