package com.tunedplus.music.data.source

import com.tunedplus.music.core.config.RemoteConfigRepository
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.StreamInfo
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.source.MusicSource
import com.tunedplus.music.core.source.SourceResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfo as NpStreamInfo
import javax.inject.Inject
import javax.inject.Singleton

/**
 * YouTube Music source powered by NewPipeExtractor. We deliberately DON'T hand-roll the
 * InnerTube API: NewPipeExtractor already implements the client-spoof (Android VR / TV) and
 * PoToken handling that ReVanced relies on, and keeps up with Google's changes. That makes this
 * the most maintainable way to survive YouTube-side breakage.
 *
 * Requires NewPipe.init(...) once at app start (see TunedApp).
 */
@Singleton
class YouTubeSource @Inject constructor(
    private val config: RemoteConfigRepository,
    private val settings: com.tunedplus.music.data.settings.SettingsStore,
) : MusicSource {

    override val type = SourceType.YOUTUBE_MUSIC

    private val cfg get() = config.config.value.forType(type)
    override val enabled: Boolean
        get() = settings.settings.value.sourceEnabled[type] ?: cfg?.enabled ?: true
    override val priority: Int
        get() = cfg?.priority ?: SourceResolver.PRIORITY_DEFAULTS[type] ?: 60

    private val yt get() = ServiceList.YouTube

    override suspend fun search(query: String): SearchResults = withContext(Dispatchers.IO) {
        val extractor = yt.getSearchExtractor(query)
        extractor.fetchPage()
        val tracks = extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .map { it.toTrack() }
        SearchResults(tracks = tracks)
    }

    override val supportsRelated: Boolean get() = true

    /**
     * Radio for [track]: the YouTube Music mix (RDAMVM…), then the regular YouTube mix (RD…),
     * then plain "related videos" as a last resort.
     */
    override suspend fun related(track: Track): List<Track> = withContext(Dispatchers.IO) {
        val videoId = runCatching { yt.streamLHFactory.getId(track.sourceId) }.getOrNull()
            ?: return@withContext emptyList()
        val mixUrls = listOf(
            "https://music.youtube.com/watch?v=$videoId&list=RDAMVM$videoId",
            "https://www.youtube.com/watch?v=$videoId&list=RD$videoId",
        )
        for (url in mixUrls) {
            val items = runCatching { PlaylistInfo.getInfo(yt, url).relatedItems }
                .getOrNull().orEmpty()
                .map { it.toTrack(canonical = true) }
                .filterNot { it.id.endsWith(videoId) }
            if (items.size >= 5) return@withContext items
        }
        runCatching {
            NpStreamInfo.getInfo(yt, track.sourceId).relatedItems
                .filterIsInstance<StreamInfoItem>()
                .map { it.toTrack(canonical = true) }
        }.getOrDefault(emptyList())
    }

    private fun StreamInfoItem.toTrack(canonical: Boolean = false): Track {
        // Mix items can carry playlist params; normalise so the same song always has one id.
        val cleanUrl = if (canonical) runCatching { yt.streamLHFactory.fromUrl(url).url }.getOrDefault(url) else url
        return Track(
            id = cleanUrl,
            sourceId = cleanUrl,
            source = type,
            title = name.orEmpty(),
            // Auto-generated music channels are named "Artist - Topic".
            artistName = uploaderName.orEmpty().removeSuffix(" - Topic"),
            thumbnailUrl = thumbnails.lastOrNull()?.url,
            durationMs = (duration.coerceAtLeast(0)) * 1000L,
            maxQuality = AudioQuality.HIGH,
        )
    }

    override suspend fun getStream(track: Track, preferred: AudioQuality): StreamInfo =
        withContext(Dispatchers.IO) {
            val info = NpStreamInfo.getInfo(yt, track.sourceId)
            val streams = info.audioStreams.filter { it.url != null }
            fun kbps(s: org.schabi.newpipe.extractor.stream.AudioStream) =
                (if (s.averageBitrate > 0) s.averageBitrate else s.bitrate).coerceAtLeast(0) / 1000
            // Opus (WebM, itag 251 ≈ 160 kbps) is clearly better than YouTube's 128 kbps AAC at
            // a similar size, so it wins whenever it's offered.
            fun isOpus(s: org.schabi.newpipe.extractor.stream.AudioStream) =
                s.format == org.schabi.newpipe.extractor.MediaFormat.WEBMA_OPUS
            val dataSaver = preferred.approxBitrateKbps <= AudioQuality.NORMAL.approxBitrateKbps
            val picked: org.schabi.newpipe.extractor.stream.AudioStream? = if (dataSaver) {
                // Data saver: the lightest stream that still sounds fine (Opus ~70 kbps).
                streams.filter { kbps(it) >= 48 }
                    .minWithOrNull(compareBy<org.schabi.newpipe.extractor.stream.AudioStream>({ !isOpus(it) }, { kbps(it) }))
                    ?: streams.minByOrNull { kbps(it) }
            } else {
                streams.maxWithOrNull(compareBy<org.schabi.newpipe.extractor.stream.AudioStream>({ isOpus(it) }, { kbps(it) }))
            }
            val audio = picked ?: error("YouTube: no audio stream for ${track.title}")
            StreamInfo(
                url = audio.url!!,
                quality = AudioQuality.from(bitrateKbps = kbps(audio), lossless = false),
                mimeType = audio.format?.mimeType,
                bitrateKbps = kbps(audio).takeIf { it > 0 },
            )
        }

    override suspend fun isHealthy(): Boolean = enabled
}
