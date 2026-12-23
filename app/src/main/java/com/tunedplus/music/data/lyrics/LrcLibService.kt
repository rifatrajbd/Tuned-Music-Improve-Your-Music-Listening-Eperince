package com.tunedplus.music.data.lyrics

import com.tunedplus.music.core.model.LyricLine
import com.tunedplus.music.core.model.Lyrics
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.artwork.ArtworkResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Synchronised lyrics from LrcLib (https://lrclib.net) — a free, open, no-auth lyrics API.
 * Provider-agnostic: works for a track from any source, matched on title + artist (+ album,
 * duration when available for a better hit). Returns synced LRC when available, else plain text.
 *
 * The exact `get` and the fuzzy `search` are fired in parallel with a short call timeout, so a
 * miss on the exact endpoint doesn't serialise into a second round-trip.
 */
@Singleton
class LrcLibService @Inject constructor(
    client: OkHttpClient,
    private val json: Json,
) {
    // Lyrics are a nice-to-have: cap the whole call so a slow API never blocks the panel long.
    private val client = client.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .build()

    /** Null = there are none. Throws when the service couldn't be reached, which says nothing about the song. */
    suspend fun fetch(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        val (title, artist) = searchTerms(track)
        if (title.isBlank()) return@withContext null
        val durationS = track.durationMs / 1000
        val getUrl = buildString {
            append("https://lrclib.net/api/get?")
            append("track_name=").append(title.enc())
            append("&artist_name=").append(artist.enc())
            // YouTube "albums" are channel names; only real album titles help the exact match.
            if (track.source != SourceType.YOUTUBE_MUSIC) track.albumTitle?.let { append("&album_name=").append(it.enc()) }
            if (durationS > 0) append("&duration=").append(durationS)
        }
        val searchUrl = "https://lrclib.net/api/search?track_name=${title.enc()}&artist_name=${artist.enc()}"
        val looseUrl = "https://lrclib.net/api/search?q=${"$artist $title".trim().enc()}"

        val unreachable = AtomicBoolean(false)
        fun get(url: String) = get(url, onUnreachable = { unreachable.set(true) })

        // Race all three; prefer the exact hit, then the best search result.
        coroutineScope {
            val exact = async { get(getUrl)?.let(::parse) }
            val fuzzy = async { get(searchUrl)?.let { best(it, durationS) }?.let(::parse) }
            val loose = async { get(looseUrl)?.let { best(it, durationS) }?.let(::parse) }
            var found = exact.await() ?: fuzzy.await() ?: loose.await()
            // The exact hit may only have plain text while another entry for the same song is timed.
            if (found?.synced == false) {
                found = get(searchUrl)?.let { best(it, durationS, timedOnly = true) }?.let(::parse) ?: found
            }
            fuzzy.cancel(); loose.cancel()
            if (found == null && unreachable.get()) throw IOException("LrcLib unreachable")
            found
        }
    }

    /**
     * Title and artist to search with. YouTube videos are titled "Artist - Title (Official
     * Video)" and uploaded by "Artist - Topic"/"ArtistVEVO", which LrcLib never matches as-is.
     */
    private fun searchTerms(track: Track): Pair<String, String> {
        val looksLikeVideo = track.source == SourceType.YOUTUBE_MUSIC ||
            Regex("""\s[-–—|]\s|\((?:official|lyric|video|audio)""", RegexOption.IGNORE_CASE).containsMatchIn(track.title)
        if (!looksLikeVideo) return track.title to track.artistName
        return ArtworkResolver.cleanYouTubeTitle(track.title, track.artistName)
    }

    private fun parse(body: String): Lyrics? {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull()
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull()
        return when {
            !synced.isNullOrBlank() -> Lyrics(parseLrc(synced), synced = true, sourceName = "LrcLib", raw = synced)
            !plain.isNullOrBlank() -> Lyrics(
                plain.lines().map { LyricLine(-1, it) }, synced = false, sourceName = "LrcLib", raw = plain,
            )
            else -> null
        }
    }

    /**
     * Search returns an array: pick the result whose length matches the song (so a live or
     * extended version doesn't win) and that has synced lyrics.
     */
    private fun best(body: String, durationS: Long, timedOnly: Boolean = false): String? = runCatching {
        val arr = json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonArray ?: return null
        arr.mapNotNull { it as? kotlinx.serialization.json.JsonObject }
            .filter { o ->
                val synced = o["syncedLyrics"]?.jsonPrimitive?.contentOrNull()
                val plain = o["plainLyrics"]?.jsonPrimitive?.contentOrNull()
                if (timedOnly) !synced.isNullOrBlank() && durationS > 0 &&
                    abs((o["duration"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0) - durationS) <= 5
                else !synced.isNullOrBlank() || !plain.isNullOrBlank()
            }
            .maxByOrNull { o ->
                var score = 0.0
                if (!o["syncedLyrics"]?.jsonPrimitive?.contentOrNull().isNullOrBlank()) score += 2
                val d = o["duration"]?.jsonPrimitive?.content?.toDoubleOrNull()
                if (durationS > 0 && d != null) {
                    val diff = abs(d - durationS)
                    score += when { diff <= 3 -> 3.0; diff <= 10 -> 1.0; diff > 30 -> -3.0; else -> 0.0 }
                }
                score
            }?.toString()
    }.getOrNull()

    private fun get(url: String, onUnreachable: () -> Unit): String? = try {
        client.newCall(Request.Builder().url(url).header("User-Agent", "Tuned").build()).execute().use {
            if (it.code >= 500 || it.code == 429) onUnreachable()
            if (it.isSuccessful) it.body?.string() else null
        }
    } catch (e: IOException) {
        onUnreachable()
        null
    }

    private fun String.enc() = java.net.URLEncoder.encode(this, "UTF-8")
    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull(): String? =
        if (this is kotlinx.serialization.json.JsonNull) null else content

    companion object {
        private val LINE = Regex("""\[(\d{2}):(\d{2})[.:](\d{2,3})]\s?(.*)""")

        /** Parse an LRC string into time-stamped lines, sorted by time. */
        fun parseLrc(lrc: String): List<LyricLine> = lrc.lines().mapNotNull { raw ->
            val m = LINE.find(raw) ?: return@mapNotNull null
            val (mm, ss, frac, text) = m.destructured
            val fracMs = frac.padEnd(3, '0').take(3).toLong()
            val startMs = mm.toLong() * 60_000 + ss.toLong() * 1_000 + fracMs
            LyricLine(startMs, text.trim())
        }.sortedBy { it.startMs }
    }
}
