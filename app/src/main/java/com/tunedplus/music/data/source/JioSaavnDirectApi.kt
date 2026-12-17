package com.tunedplus.music.data.source

import android.util.Base64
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
    fun searchSongs(query: String, limit: Int = 25): List<Track> {
        val root = call("search.getResults", "q" to query, "n" to limit.toString(), "p" to "1")
        return root.obj()?.get("results")?.arr().orEmpty().mapNotNull { it.obj()?.toTrack() }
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

    // ---- internals ------------------------------------------------------------------------------

    private fun call(method: String, vararg params: Pair<String, String>): JsonElement {
        val url = buildString {
            append("https://www.jiosaavn.com/api.php?__call=").append(method)
            append("&_format=json&_marker=0&ctx=web6dot0&api_version=4")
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
    }
}
