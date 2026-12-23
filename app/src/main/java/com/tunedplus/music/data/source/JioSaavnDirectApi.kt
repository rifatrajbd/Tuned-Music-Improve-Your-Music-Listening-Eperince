package com.tunedplus.music.data.source

import android.util.Base64
import com.tunedplus.music.core.model.Album
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.StreamInfo
import com.tunedplus.music.core.model.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Talks to JioSaavn's own web API (`www.jiosaavn.com/api.php`) — no third-party server in
 * between. Song links come back DES-ECB encrypted with a fixed, publicly documented key; after
 * decrypting, the `_96` suffix is swapped for `_160` / `_320` to choose the quality.
 *
 * Unofficial and undocumented: JioSaavn can change it at any time, which is why
 * [JioSaavnSource] can fall back to the API server.
 *
 * Reference: github.com/sagarithm/jiosaavn (Apache-2.0), re-implemented here in Kotlin.
 */
@Singleton
class JioSaavnDirectApi @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    /**
     * Song search that puts the real recording first.
     *
     * JioSaavn's plain search is often flooded with covers, lofi, karaoke and instrumental
     * versions ("Shape of You" returns none of Ed Sheeran's); its autocomplete knows the real
     * song. So: merge both, then rank by popularity, pushing versions you didn't ask for down.
     */
    fun searchSongs(query: String, limit: Int = 25, smart: Boolean = true): List<Track> {
        if (!smart) {
            // Feeds (Home rows) keep JioSaavn's own order.
            return call("search.getResults", "q" to query, "n" to limit.toString(), "p" to "1")
                .obj()?.get("results")?.arr().orEmpty().mapNotNull { it.obj()?.toTrack() }
        }
        val found = LinkedHashMap<String, Hit>()
        // Autocomplete's songs: the originals. Fetch their full details in one call.
        runCatching {
            val ids = call("autocomplete.get", "query" to query).obj()?.get("songs")?.obj()
                ?.get("data")?.arr().orEmpty().mapNotNull { it.obj()?.str("id") }
            if (ids.isNotEmpty()) {
                call("song.getDetails", "pids" to ids.joinToString(",")).obj()?.get("songs")?.arr().orEmpty()
                    .forEach { el -> el.obj()?.toHit(0)?.let { found.putIfAbsent(it.track.id, it) } }
            }
        }.onFailure { android.util.Log.w("JioSaavn", "autocomplete failed: ${it.message}") }
        call("search.getResults", "q" to query, "n" to limit.toString(), "p" to "1")
            .obj()?.get("results")?.arr().orEmpty()
            .forEachIndexed { i, el -> el.obj()?.toHit(i + 1)?.let { found.putIfAbsent(it.track.id, it) } }
        return rank(query, found.values.toList()).take(limit)
    }

    private class Hit(val track: Track, val plays: Long, val instrumental: Boolean, val position: Int)

    private fun rank(query: String, hits: List<Hit>): List<Track> {
        val q = query.lowercase()
        val qWords = words(q)
        fun score(h: Hit): Double {
            val t = h.track
            val text = "${t.title} ${t.albumTitle.orEmpty()}".lowercase()
            var s = kotlin.math.log10(h.plays + 1.0)
            // A version the query didn't ask for (cover, lofi, karaoke…) sinks far down.
            val textWords = words(text)
            val variant = VARIANTS.any { v ->
                val present = if (' ' in v || '-' in v) v in text else v in textWords
                present && v !in qWords && v !in q
            } || (h.instrumental && "instrumental" !in qWords)
            if (variant) s -= 6
            // Naming the artist in the query: strongly prefer that artist.
            val artistWords = words(t.artistName.lowercase())
            if (artistWords.isNotEmpty() && artistWords.any { it.length > 2 && it in qWords }) s += 3
            // Exact title match beats a song that merely contains the words.
            val title = t.title.lowercase().substringBefore(" (").trim()
            if (title.isNotEmpty() && (q == title || q.startsWith("$title ") || q.endsWith(" $title"))) s += 1
            // Prefer the original album over "Best of" compilations of the same recording.
            if (COMPILATIONS.any { it in t.albumTitle.orEmpty().lowercase() }) s -= 0.3
            return s - h.position * 0.02
        }
        // Same song on several albums: keep the best-ranked copy only.
        return hits.sortedByDescending(::score)
            .distinctBy { "${it.track.title.lowercase().substringBefore(" (").trim()}|${it.track.artistName.lowercase()}" }
            .map { it.track }
    }

    private fun words(s: String) = s.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()

    private fun JsonObject.toHit(position: Int): Hit? {
        val track = toTrack() ?: return null
        return Hit(
            track = track,
            plays = str("play_count")?.toLongOrNull() ?: 0L,
            instrumental = str("language") == "instrumental",
            position = position,
        )
    }

    /** Artist name → portrait URL. */
    fun searchArtists(query: String, limit: Int = 12): List<Pair<String, String?>> {
        val root = call("search.getArtistResults", "q" to query, "n" to limit.toString(), "p" to "1")
        return root.obj()?.get("results")?.arr().orEmpty().mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val name = (o.str("name") ?: o.str("title"))?.decodeHtml() ?: return@mapNotNull null
            name to o.str("image")?.hiResImage()
        }
    }

    fun searchAlbums(query: String, limit: Int = 20): List<Album> {
        val root = call("search.getAlbumResults", "q" to query, "n" to limit.toString(), "p" to "1")
        return root.obj()?.get("results")?.arr().orEmpty().mapNotNull { el ->
            val o = el.obj() ?: return@mapNotNull null
            val info = o["more_info"]?.obj()
            Album(
                id = o.str("id") ?: return@mapNotNull null,
                title = o.str("title")?.decodeHtml()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                // Soundtracks and compilations have no primary artist, only a "music" credit.
                artistName = (o.str("subtitle")?.takeIf { it.isNotBlank() } ?: info?.str("music")).orEmpty().decodeHtml(),
                thumbnailUrl = o.str("image")?.hiResImage(),
                year = o.str("year")?.toIntOrNull(),
                source = SourceType.JIOSAAVN,
            )
        }
    }

    fun albumTracks(albumId: String): List<Track> =
        call("content.getAlbumDetails", "albumid" to albumId).obj()
            ?.get("list")?.arr().orEmpty().mapNotNull { it.obj()?.toTrack() }

    fun stream(songId: String, preferred: AudioQuality): StreamInfo {
        val root = call("song.getDetails", "pids" to songId).obj() ?: throw IOException("JioSaavn: empty response")
        val song = root["songs"]?.arr()?.firstOrNull()?.obj()
            ?: root[songId]?.obj()
            ?: throw IOException("JioSaavn: song $songId not found")
        val info = song["more_info"]?.obj()
        val encrypted = info?.str("encrypted_media_url") ?: song.str("encrypted_media_url")
            ?: throw IOException("JioSaavn: no media url for $songId")
        val has320 = (info?.str("320kbps") ?: song.str("320kbps")) == "true"
        val kbps = when {
            preferred == AudioQuality.LOW -> 96
            preferred.approxBitrateKbps <= AudioQuality.NORMAL.approxBitrateKbps -> 160
            has320 -> 320
            else -> 160
        }
        val url = decrypt(encrypted).replace(QUALITY_SUFFIX, "_$kbps.mp4")
        return StreamInfo(
            url = url,
            quality = AudioQuality.from(bitrateKbps = kbps, lossless = false),
            mimeType = "audio/mp4",
            bitrateKbps = kbps,
        )
    }

    /**
     * JioSaavn's own "you might also like" for a song: about 15 songs in the same language and
     * mood. Only the app context (`ctx=android`) answers this; the web context returns nothing.
     */
    fun recommendations(songId: String): List<Track> {
        val root = call("reco.getreco", "pid" to songId, ctx = "android")
        val list = root.obj()?.get(songId)?.arr() ?: root.arr()
        return list.orEmpty().mapNotNull { it.obj()?.toTrack() }
    }

    // ---- internals ------------------------------------------------------------------------------

    private fun call(method: String, vararg params: Pair<String, String>, ctx: String = "web6dot0"): JsonElement {
        val url = buildString {
            append("https://www.jiosaavn.com/api.php?__call=").append(method)
            append("&_format=json&_marker=0&ctx=").append(ctx).append("&api_version=4")
            params.forEach { (k, v) -> append('&').append(k).append('=').append(java.net.URLEncoder.encode(v, "UTF-8")) }
        }
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val body = client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("JioSaavn: HTTP ${r.code}")
            r.body?.string() ?: throw IOException("JioSaavn: empty body")
        }
        return json.parseToJsonElement(body)
    }

    private fun JsonObject.toTrack(): Track? {
        if (str("type") != null && str("type") != "song") return null
        val id = str("id") ?: return null
        val info = this["more_info"]?.obj()
        val primary = info?.get("artistMap")?.obj()?.get("primary_artists")?.arr()
            ?.mapNotNull { it.obj()?.str("name") }?.takeIf { it.isNotEmpty() }?.joinToString(", ")
        val artist = primary ?: str("subtitle")?.substringBefore(" - ").orEmpty()
        return Track(
            id = id,
            sourceId = id,
            source = SourceType.JIOSAAVN,
            title = (str("title") ?: str("song")).orEmpty().decodeHtml(),
            artistName = artist.decodeHtml(),
            albumTitle = info?.str("album")?.decodeHtml(),
            thumbnailUrl = str("image")?.hiResImage(),
            durationMs = (info?.str("duration")?.toLongOrNull() ?: 0L) * 1000,
            maxQuality = if (info?.str("320kbps") == "true") AudioQuality.HIGH else AudioQuality.NORMAL,
            explicit = str("explicit_content") == "1",
        )
    }

    private fun decrypt(encrypted: String): String {
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(DES_KEY.toByteArray(Charsets.US_ASCII), "DES"))
        val bytes = cipher.doFinal(Base64.decode(encrypted.trim(), Base64.DEFAULT))
        return String(bytes, Charsets.UTF_8).trim()
    }

    private fun JsonElement.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement.arr(): JsonArray? = this as? JsonArray
    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content

    /** 50x50 / 150x150 thumbnails → 500x500. */
    private fun String.hiResImage() = replace(IMAGE_SIZE, "500x500")

    @Suppress("DEPRECATION")
    private fun String.decodeHtml(): String =
        android.text.Html.fromHtml(this, android.text.Html.FROM_HTML_MODE_LEGACY).toString()

    private companion object {
        const val DES_KEY = "38346591"
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        val QUALITY_SUFFIX = Regex("""_(12|48|96|160|320)\.mp4""")
        val IMAGE_SIZE = Regex("""\d{2,3}x\d{2,3}""")
        val VARIANTS = listOf(
            "cover", "karaoke", "instrumental", "lofi", "lo-fi", "slowed", "reverb", "sped up",
            "8d", "remix", "piano", "acoustic", "live", "unplugged", "tribute", "originally performed",
            "made famous", "in the style of", "mashup", "bgm", "ringtone", "flute", "guitar",
        )
        val COMPILATIONS = listOf("best of", "hits", "collection", "top ", "essentials", "music day", "dose")
    }
}
