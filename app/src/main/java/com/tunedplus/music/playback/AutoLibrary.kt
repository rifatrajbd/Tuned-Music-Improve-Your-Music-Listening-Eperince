package com.tunedplus.music.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.artwork.ArtworkResolver
import com.tunedplus.music.data.db.HistoryDao
import com.tunedplus.music.data.db.PlaylistDao
import com.tunedplus.music.data.db.SongDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The browse tree Android Auto (and other media browsers) show:
 * Liked songs · Playlists → each playlist · Recently played · Downloads.
 * Tapping a song plays it within its list, like it does in the app.
 */
@OptIn(UnstableApi::class)
@Singleton
class AutoLibrary @Inject constructor(
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val historyDao: HistoryDao,
    private val queueStore: PlaybackQueueStore,
    private val artwork: ArtworkResolver,
) : MediaLibrarySession.Callback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The list each song was last shown in, so a tap can queue the whole list. */
    private val shownIn = ConcurrentHashMap<String, List<Track>>()

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Tuned"), params))

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = future {
        val track = queueStore.track(mediaId) ?: songDao.byId(mediaId)?.toTrack()
        if (track != null) LibraryResult.ofItem(playable(track), null)
        else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val items: List<MediaItem> = when {
            parentId == ROOT -> listOf(
                folder(LIKED, "Liked songs"),
                folder(PLAYLISTS, "Playlists"),
                folder(RECENT, "Recently played"),
                folder(DOWNLOADS, "Downloads"),
            )
            parentId == LIKED -> songs(songDao.likedSongs().first().map { it.toTrack() })
            parentId == RECENT -> songs(historyDao.recentlyPlayed().first().map { it.toTrack() })
            parentId == DOWNLOADS -> songs(songDao.downloadedSongs().first().map { it.toTrack() })
            parentId == PLAYLISTS -> playlistDao.summaries().first().map { p ->
                folder("$PLAYLIST_PREFIX${p.id}", p.name, subtitle = "${p.songCount} songs", art = p.cover)
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> {
                val id = parentId.removePrefix(PLAYLIST_PREFIX).toLongOrNull() ?: -1
                songs(playlistDao.songsIn(id).first().map { it.toTrack() })
            }
            else -> emptyList()
        }
        val from = (page * pageSize).coerceAtMost(items.size)
        val to = (from + pageSize).coerceAtMost(items.size)
        LibraryResult.ofItemList(ImmutableList.copyOf(items.subList(from, to)), params)
    }

    /** Items from our own app already carry their URI; ones from Auto carry only an id. */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> {
        if (mediaItems.all { it.localConfiguration != null }) return Futures.immediateFuture(mediaItems)
        return future {
            mediaItems.mapNotNull { item ->
                if (item.localConfiguration != null) item
                else (queueStore.track(item.mediaId) ?: songDao.byId(item.mediaId)?.toTrack())?.let(::playable)
            }.toMutableList()
        }
    }

    /** A single song tapped in Auto plays within the list it was shown in. */
    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val single = mediaItems.singleOrNull()
        val list = single?.takeIf { it.localConfiguration == null }?.let { shownIn[it.mediaId] }
        if (single != null && list != null) {
            val index = list.indexOfFirst { it.id == single.mediaId }.coerceAtLeast(0)
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(list.map(::playable), index, startPositionMs)
            )
        }
        return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
    }

    private fun songs(tracks: List<Track>): List<MediaItem> {
        tracks.forEach { shownIn[it.id] = tracks }
        return tracks.map(::playable)
    }

    private fun playable(track: Track): MediaItem {
        queueStore.remember(track)
        val art = artwork.cached(track) ?: artwork.instantFallback(track)
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(PlaybackQueueStore.uriFor(track.id))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artistName)
                    .setAlbumTitle(track.albumTitle)
                    .setArtworkUri(art?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()
    }

    private fun folder(id: String, title: String, subtitle: String? = null, art: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(art?.let(Uri::parse))
                    .setIsPlayable(false)
                    .setIsBrowsable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(Bundle())
                    .build()
            )
            .build()

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val f = SettableFuture.create<T>()
        scope.launch { runCatching { block() }.fold({ f.set(it) }, { f.setException(it) }) }
        return f
    }

    companion object {
        private const val ROOT = "root"
        private const val LIKED = "liked"
        private const val PLAYLISTS = "playlists"
        private const val PLAYLIST_PREFIX = "playlist:"
        private const val RECENT = "recent"
        private const val DOWNLOADS = "downloads"
    }
}
