package com.tunedplus.music.data.db

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import android.content.Context
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import kotlinx.coroutines.flow.Flow

class Converters {
    @TypeConverter fun sourceToString(s: SourceType) = s.name
    @TypeConverter fun stringToSource(s: String) = SourceType.valueOf(s)
    @TypeConverter fun qualityToString(q: AudioQuality) = q.name
    @TypeConverter fun stringToQuality(s: String) = AudioQuality.valueOf(s)
}

@Dao
interface SongDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: SongEntity)

    @Query("SELECT * FROM songs WHERE liked = 1 ORDER BY likedAt DESC")
    fun likedSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE downloaded = 1 ORDER BY addedAt DESC")
    fun downloadedSongs(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): SongEntity?

    @Query("UPDATE songs SET liked = :liked, likedAt = :ts WHERE id = :id")
    suspend fun setLiked(id: String, liked: Boolean, ts: Long?)

    @Query("SELECT EXISTS(SELECT 1 FROM songs WHERE id = :id AND liked = 1)")
    fun isLiked(id: String): Flow<Boolean>

    @Query("UPDATE songs SET downloaded = :downloaded, localPath = :path WHERE id = :id")
    suspend fun setDownloaded(id: String, downloaded: Boolean, path: String?)

    @Query("SELECT EXISTS(SELECT 1 FROM songs WHERE id = :id AND downloaded = 1)")
    fun isDownloaded(id: String): Flow<Boolean>

    @Query("SELECT localPath FROM songs WHERE id = :id AND downloaded = 1 LIMIT 1")
    suspend fun localPath(id: String): String?

    @Query("SELECT * FROM songs")
    suspend fun all(): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(song: SongEntity)
}

@Dao
interface HistoryDao {
    @Insert
    suspend fun record(event: PlayEventEntity)

    /** Most-recently-played, one row per song. */
    @Query(
        "SELECT * FROM play_events WHERE id IN " +
            "(SELECT MAX(id) FROM play_events GROUP BY songId) ORDER BY playedAt DESC LIMIT 100"
    )
    fun recentlyPlayed(): Flow<List<PlayEventEntity>>

    /** Top songs by play count. */
    @Query(
        "SELECT * FROM play_events WHERE id IN " +
            "(SELECT MAX(id) FROM play_events GROUP BY songId) " +
            "ORDER BY (SELECT COUNT(*) FROM play_events e WHERE e.songId = play_events.songId) DESC LIMIT 50"
    )
    fun topSongs(): Flow<List<PlayEventEntity>>

    @Query("SELECT artistName, COUNT(*) AS plays FROM play_events GROUP BY artistName ORDER BY plays DESC LIMIT 50")
    fun topArtists(): Flow<List<ArtistPlays>>

    @Query("SELECT COUNT(*) FROM play_events")
    fun totalPlays(): Flow<Int>

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM play_events")
    fun totalListenedMs(): Flow<Long>

    @Query("DELETE FROM play_events")
    suspend fun clear()

    @Query("SELECT * FROM play_events ORDER BY playedAt")
    suspend fun all(): List<PlayEventEntity>
}

@Dao
interface LyricsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(lyrics: LyricsEntity)

    @Query("SELECT * FROM lyrics WHERE songId = :songId LIMIT 1")
    suspend fun byId(songId: String): LyricsEntity?

    @Query("DELETE FROM lyrics")
    suspend fun clear()
}

@Dao
interface PlaylistDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun create(playlist: PlaylistEntity): Long

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun playlists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSong(ref: PlaylistSongCrossRef)

    @Query(
        "SELECT s.* FROM songs s JOIN playlist_songs ps ON s.id = ps.songId " +
            "WHERE ps.playlistId = :playlistId ORDER BY ps.position"
    )
    fun songsIn(playlistId: Long): Flow<List<SongEntity>>

    @Query(
        "SELECT p.id, p.name, p.createdAt, " +
            "(SELECT COUNT(*) FROM playlist_songs ps WHERE ps.playlistId = p.id) AS songCount, " +
            "(SELECT s.thumbnailUrl FROM playlist_songs ps JOIN songs s ON s.id = ps.songId " +
            "WHERE ps.playlistId = p.id ORDER BY ps.position LIMIT 1) AS cover " +
            "FROM playlists p ORDER BY p.createdAt DESC"
    )
    fun summaries(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :id LIMIT 1")
    fun playlist(id: Long): Flow<PlaylistEntity?>

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :id")
    suspend fun clearSongs(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSong(playlistId: Long, songId: String)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query("SELECT * FROM playlists")
    suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_songs")
    suspend fun allRefs(): List<PlaylistSongCrossRef>
}

/** A playlist with its song count and the first song's cover, for lists. */
data class PlaylistSummary(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val songCount: Int,
    val cover: String?,
)

@Database(
    entities = [SongEntity::class, PlayEventEntity::class, PlaylistEntity::class, PlaylistSongCrossRef::class, LyricsEntity::class],
    version = 3,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class TunedDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun historyDao(): HistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsDao(): LyricsDao

    companion object {
        /** v2 -> v3: lyrics cache table. Non-destructive so the library survives the upgrade. */
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS lyrics (" +
                        "songId TEXT NOT NULL PRIMARY KEY, content TEXT NOT NULL, " +
                        "synced INTEGER NOT NULL, sourceName TEXT NOT NULL, fetchedAt INTEGER NOT NULL)"
                )
            }
        }

        fun build(context: Context): TunedDatabase =
            Room.databaseBuilder(context, TunedDatabase::class.java, "tuned.db")
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build()
    }
}
