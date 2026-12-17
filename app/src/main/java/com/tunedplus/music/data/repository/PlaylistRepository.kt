package com.tunedplus.music.data.repository

import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.db.PlaylistDao
import com.tunedplus.music.data.db.PlaylistEntity
import com.tunedplus.music.data.db.PlaylistSongCrossRef
import com.tunedplus.music.data.db.PlaylistSummary
import com.tunedplus.music.data.db.SongDao
import com.tunedplus.music.data.db.SongEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** User playlists, stored in Room alongside the rest of the library. */
@Singleton
class PlaylistRepository @Inject constructor(
    private val dao: PlaylistDao,
    private val songDao: SongDao,
) {
    val playlists: Flow<List<PlaylistSummary>> = dao.summaries()

    fun playlist(id: Long): Flow<PlaylistEntity?> = dao.playlist(id)

    fun tracks(id: Long): Flow<List<Track>> = dao.songsIn(id).map { list -> list.map { it.toTrack() } }

    suspend fun create(name: String): Long = dao.create(PlaylistEntity(name = name.trim().ifBlank { "My playlist" }))

    suspend fun rename(id: Long, name: String) { if (name.isNotBlank()) dao.rename(id, name.trim()) }

    suspend fun delete(id: Long) {
        dao.clearSongs(id)
        dao.delete(id)
    }

    /** Add [track] at the end of the playlist (moving it there if it's already in it). */
    suspend fun add(playlistId: Long, track: Track) {
        // Keep an existing row (it may be liked or downloaded); only add the song if it's new.
        songDao.insertIfAbsent(SongEntity.from(track))
        dao.addSong(PlaylistSongCrossRef(playlistId, track.id, dao.maxPosition(playlistId) + 1))
    }

    suspend fun remove(playlistId: Long, trackId: String) = dao.removeSong(playlistId, trackId)
}
