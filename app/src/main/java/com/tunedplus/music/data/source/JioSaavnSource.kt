package com.tunedplus.music.data.source

import com.tunedplus.music.core.config.RemoteConfigRepository
import com.tunedplus.music.core.model.Album
import com.tunedplus.music.core.model.Artist
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.StreamInfo
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.source.MusicSource
import com.tunedplus.music.core.source.SourceResolver
import com.tunedplus.music.data.settings.JioSaavnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * JioSaavn: DRM-free AAC up to 320 kbps. Tuned's reliability floor — when another source
 * hiccups, failover lands here so the app never goes silent.
 *
 * Two ways in, chosen in Settings → Music sources ([JioSaavnMode]):
 *  - **Direct**: jiosaavn.com's own web API ([JioSaavnDirectApi]); no third-party server.
 *  - **API server**: an unofficial REST wrapper (saavn.dev schema; base URL from RemoteConfig
 *    or Settings).
 *  - **Auto** (default): direct first, the server if direct fails or returns nothing.
 * Song ids are JioSaavn's own on both, so a song found one way streams the other way too.
 */
@Singleton
class JioSaavnSource @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val config: RemoteConfigRepository,
    private val settings: com.tunedplus.music.data.settings.SettingsStore,
    private val direct: JioSaavnDirectApi,
) : MusicSource {

    override val type = SourceType.JIOSAAVN

    private val cfg get() = config.config.value.forType(type)
    override val enabled: Boolean
        get() = settings.settings.value.sourceEnabled[type] ?: cfg?.enabled ?: true
    override val priority: Int
        get() = cfg?.priority ?: SourceResolver.PRIORITY_DEFAULTS[type] ?: 50

    private val baseUrl: String
        get() = (settings.settings.value.sourceBaseUrl[type]?.takeIf { it.isNotBlank() }
            ?: cfg?.baseUrl ?: DEFAULT_BASE).trimEnd('/')

    private val mode get() = settings.settings.value.jioSaavnMode

    /**
     * Run [viaDirect] or [viaServer] per the connection mode. In Auto, the server is used when
     * direct throws or its result fails [usable].
     */
    private suspend fun <T> route(
        viaDirect: () -> T,
        viaServer: suspend () -> T,
        usable: (T) -> Boolean = { true },
    ): T = withContext(Dispatchers.IO) {
        when (mode) {
            JioSaavnMode.DIRECT -> viaDirect()
            JioSaavnMode.SERVER -> viaServer()
            JioSaavnMode.AUTO -> runCatching { viaDirect() }
                .onFailure { android.util.Log.w("JioSaavn", "direct failed, using server: ${it.message}") }
                .getOrNull()?.takeIf(usable)
                ?: viaServer()
        }
    }

    override suspend fun search(query: String): SearchResults =
        route({ SearchResults(tracks = direct.searchSongs(query)) }, { serverSearch(query) }) { it.tracks.isNotEmpty() }

    private suspend fun serverSearch(query: String): SearchResults = withContext(Dispatchers.IO) {
        val body = get("$baseUrl/api/search/songs?query=${query.encode()}&limit=25")
            ?: return@withContext SearchResults()
        val results = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val list = root["data"]?.jsonObject?.get("results")?.jsonArray ?: return@runCatching emptyList()
            list.map { el ->
                val o = el.jsonObject
                val artists = o["artists"]?.jsonObject?.get("primary")?.jsonArray
                    ?.joinToString { it.jsonObject["name"]?.jsonPrimitive?.content.orEmpty() }
                Track(
                    id = o["id"]?.jsonPrimitive?.content.orEmpty(),
                    sourceId = o["id"]?.jsonPrimitive?.content.orEmpty(),
                    source = type,
                    title = o["name"]?.jsonPrimitive?.content.orEmpty().decodeHtml(),
                    artistName = artists.orEmpty().decodeHtml(),
                    albumTitle = o["album"]?.jsonObject?.get("name")?.jsonPrimitive?.content?.decodeHtml(),
                    thumbnailUrl = o["image"]?.jsonArray?.lastOrNull()
                        ?.jsonObject?.get("url")?.jsonPrimitive?.content,
                    durationMs = (o["duration"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L) * 1000,
                    maxQuality = AudioQuality.HIGH,
                )
            }
        }.getOrDefault(emptyList())
        SearchResults(tracks = results)
    }

    // Albums come from jiosaavn.com itself, so there are none in "API server" mode.
    override suspend fun searchAlbums(query: String): List<Album> =
        if (mode == JioSaavnMode.SERVER) emptyList() else withContext(Dispatchers.IO) { direct.searchAlbums(query) }

    override suspend fun albumTracks(albumId: String): List<Track> =
        if (mode == JioSaavnMode.SERVER) emptyList() else withContext(Dispatchers.IO) { direct.albumTracks(albumId) }

    /** Real artists only: the catalogue is full of joined credits ("A;B;C") and faceless entries. */
    override suspend fun findArtists(query: String): List<Artist> =
        searchArtists(query, 15).mapNotNull { (name, image) ->
            val portrait = image?.takeUnless { "artist-default" in it }
            if (';' in name || (portrait == null && !name.equals(query.trim(), ignoreCase = true))) return@mapNotNull null
            Artist(id = name, name = name, thumbnailUrl = portrait, source = type)
        }

    /** Look up a real artist portrait (name + image). */
    suspend fun searchArtistPick(query: String): Pair<String, String?>? =
        route({ direct.searchArtists(query, 1).firstOrNull() }, { serverArtistPick(query) }) { it != null }

    private suspend fun serverArtistPick(query: String): Pair<String, String?>? = withContext(Dispatchers.IO) {
        val body = get("$baseUrl/api/search/artists?query=${query.encode()}&limit=1") ?: return@withContext null
        runCatching {
            val results = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("results")?.jsonArray
            val a = results?.firstOrNull()?.jsonObject ?: return@runCatching null
            val name = a["name"]?.jsonPrimitive?.content ?: return@runCatching null
            val img = a["image"]?.jsonArray?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
            name to img
        }.getOrNull()
    }

    /** Artist search with portraits (name → image URL) for the onboarding picker. */
    suspend fun searchArtists(query: String, limit: Int = 12): List<Pair<String, String?>> =
        route({ direct.searchArtists(query, limit) }, { serverArtists(query, limit) }) { it.isNotEmpty() }

    private suspend fun serverArtists(query: String, limit: Int): List<Pair<String, String?>> = withContext(Dispatchers.IO) {
        val body = get("$baseUrl/api/search/artists?query=${query.encode()}&limit=$limit")
            ?: return@withContext emptyList()
        runCatching {
            val results = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("results")?.jsonArray
            results?.mapNotNull { el ->
                val a = el.jsonObject
                val name = a["name"]?.jsonPrimitive?.content?.decodeHtml() ?: return@mapNotNull null
                val img = a["image"]?.jsonArray?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
                name to img
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** Artist-name search for the onboarding picker. */
    suspend fun searchArtistNames(query: String, limit: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val body = get("$baseUrl/api/search/artists?query=${query.encode()}&limit=$limit")
            ?: return@withContext emptyList()
        runCatching {
            val results = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject?.get("results")?.jsonArray
            results?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.content?.decodeHtml() }.orEmpty()
        }.getOrDefault(emptyList())
    }

    override suspend fun getHome(): List<com.tunedplus.music.core.model.HomeSection> {
        // Build a lightweight home feed from a few seed queries (works without a fragile
        // provider-specific "modules" schema), biased by the Content language/country settings.
        val s = settings.settings.value
        val lang = com.tunedplus.music.data.settings.ContentLocales.languageName(s.contentLanguage)
        val country = com.tunedplus.music.data.settings.ContentLocales.countryName(s.contentCountry)
        val seeds = buildList {
            if (lang != null) {
                add("Trending in $lang" to "$lang top hits")
                add("New $lang Releases" to "new $lang songs")
            } else {
                add("Trending" to "top hits")
                add("New Releases" to "new songs")
            }
            if (country != null) add("Popular in $country" to "$country top songs")
            add("Chill" to "lofi chill")
        }
        // All rows in parallel — fetching them one after another made Home wait for the sum.
        return kotlinx.coroutines.coroutineScope {
            seeds.map { (title, query) ->
                async {
                    val tracks = runCatching {
                        route({ direct.searchSongs(query, smart = false) }, { serverSearch(query).tracks }) { it.isNotEmpty() }
                            .take(15)
                    }.getOrDefault(emptyList())
                    if (tracks.isEmpty()) null else com.tunedplus.music.core.model.HomeSection(title, tracks)
                }
            }.awaitAll().filterNotNull()
        }
    }

    /** Up next after a JioSaavn song comes from JioSaavn's own recommendations, not YouTube. */
    override val supportsRelated: Boolean get() = mode != JioSaavnMode.SERVER

    override suspend fun related(track: Track): List<Track> = withContext(Dispatchers.IO) {
        runCatching { direct.recommendations(track.sourceId) }
            .onFailure { android.util.Log.w("JioSaavn", "recommendations failed: ${it.message}") }
            .getOrDefault(emptyList())
    }

    override suspend fun getStream(track: Track, preferred: AudioQuality): StreamInfo =
        route({ direct.stream(track.sourceId, preferred) }, { serverStream(track) })

    private suspend fun serverStream(track: Track): StreamInfo =
        withContext(Dispatchers.IO) {
            val body = get("$baseUrl/api/songs/${track.sourceId}") ?: error("JioSaavn: empty response")
            val root = json.parseToJsonElement(body).jsonObject
            val song = root["data"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: error("JioSaavn: no song data")
            val urls = song["downloadUrl"]?.jsonArray ?: error("JioSaavn: no download urls")
            val best = urls.last().jsonObject // last = highest quality (320kbps)
            StreamInfo(
                url = best["url"]?.jsonPrimitive?.content ?: error("JioSaavn: missing url"),
                quality = AudioQuality.HIGH,
                mimeType = "audio/mp4",
            )
        }

    private fun get(url: String): String? =
        client.newCall(Request.Builder().url(url).build()).execute()
            .use { if (it.isSuccessful) it.body?.string() else null }

    private fun String.encode() = java.net.URLEncoder.encode(this, "UTF-8")

    /** JioSaavn returns HTML-encoded text (e.g. &quot;, &amp;). Decode it for display. */
    @Suppress("DEPRECATION")
    private fun String.decodeHtml(): String =
        android.text.Html.fromHtml(this, android.text.Html.FROM_HTML_MODE_LEGACY).toString()

    companion object {
        // A public, DRM-free JioSaavn API instance (sumitkolhe-schema). Override in Settings.
        const val DEFAULT_BASE = "https://saavn-api.nandanvarma.com"
    }
}
