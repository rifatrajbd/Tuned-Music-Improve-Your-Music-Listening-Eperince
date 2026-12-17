package com.tunedplus.music.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.tunedplus.music.BuildConfig
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.data.db.PlayEventEntity
import com.tunedplus.music.data.db.PlaylistEntity
import com.tunedplus.music.data.db.PlaylistSongCrossRef
import com.tunedplus.music.data.db.SongEntity
import com.tunedplus.music.data.db.TunedDatabase
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** What a backup held, to tell the user what was saved or restored. */
data class BackupSummary(val songs: Int, val liked: Int, val playlists: Int, val plays: Int)

/**
 * Backs up the library to one JSON file the user picks (Drive, Downloads, anywhere): songs with
 * their liked state, playlists, listening history and all settings. Restore merges into the
 * current library rather than wiping it, so restoring twice doesn't duplicate anything.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: TunedDatabase,
    private val settings: SettingsStore,
) {
    suspend fun backup(uri: Uri): BackupSummary = withContext(Dispatchers.IO) {
        val songs = db.songDao().all()
        val playlists = db.playlistDao().allPlaylists()
        val refs = db.playlistDao().allRefs()
        val plays = db.historyDao().all()
        val json = JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("exportedAt", System.currentTimeMillis())
            .put("songs", JSONArray(songs.map { it.toJson() }))
            .put("playlists", JSONArray(playlists.map {
                JSONObject().put("id", it.id).put("name", it.name).put("createdAt", it.createdAt)
            }))
            .put("playlistSongs", JSONArray(refs.map {
                JSONObject().put("playlistId", it.playlistId).put("songId", it.songId).put("position", it.position)
            }))
            .put("history", JSONArray(plays.map { it.toJson() }))
            .put("settings", settings.exportJson())
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toString().toByteArray()) }
            ?: throw IOException("Couldn't open the backup file for writing")
        BackupSummary(songs.size, songs.count { it.liked }, playlists.size, plays.size)
    }

    suspend fun restore(uri: Uri): BackupSummary = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: throw IOException("Couldn't open the backup file")
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json == null || json.optString("format") != FORMAT) throw IOException("This isn't a Tuned backup file")

        val songs = json.optJSONArray("songs").objects().mapNotNull { runCatching { songFrom(it) }.getOrNull() }
        val playlists = json.optJSONArray("playlists").objects()
        val refs = json.optJSONArray("playlistSongs").objects()
        val plays = json.optJSONArray("history").objects().mapNotNull { runCatching { playFrom(it) }.getOrNull() }

        db.withTransaction {
            val songDao = db.songDao()
            for (song in songs) {
                val existing = songDao.byId(song.id)
                // Keep what's already on this phone (downloads); take the liked state from either.
                val merged = if (existing == null) song else existing.copy(
                    liked = existing.liked || song.liked,
                    likedAt = existing.likedAt ?: song.likedAt,
                )
                songDao.upsert(merged)
            }

            // Playlists get new ids here; one with the same name and creation time is the same list.
            val playlistDao = db.playlistDao()
            val current = playlistDao.allPlaylists()
            val idMap = HashMap<Long, Long>()
            for (p in playlists) {
                val oldId = p.optLong("id")
                val name = p.optString("name")
                if (name.isBlank()) continue
                val createdAt = p.optLong("createdAt", System.currentTimeMillis())
                val same = current.firstOrNull { it.name == name && it.createdAt == createdAt }
                idMap[oldId] = same?.id ?: playlistDao.create(PlaylistEntity(name = name, createdAt = createdAt))
            }
            for (r in refs) {
                val newId = idMap[r.optLong("playlistId")] ?: continue
                val songId = r.optString("songId")
                if (songId.isBlank()) continue
                if (songDao.byId(songId) == null) continue
                playlistDao.addSong(PlaylistSongCrossRef(newId, songId, r.optInt("position")))
            }

            val historyDao = db.historyDao()
            val seen = historyDao.all().map { it.songId to it.playedAt }.toHashSet()
            plays.filter { (it.songId to it.playedAt) !in seen }.forEach { historyDao.record(it) }
        }
        json.optJSONObject("settings")?.let { settings.importJson(it) }
        BackupSummary(songs.size, songs.count { it.liked }, playlists.size, plays.size)
    }

    private fun SongEntity.toJson() = JSONObject()
        .put("id", id).put("sourceId", sourceId).put("source", source.name)
        .put("title", title).put("artistName", artistName).put("albumTitle", albumTitle)
        .put("thumbnailUrl", thumbnailUrl).put("durationMs", durationMs).put("maxQuality", maxQuality.name)
        .put("liked", liked).put("likedAt", likedAt).put("addedAt", addedAt)

    /** Downloads aren't in the backup (files stay on the old phone), so restored songs stream. */
    private fun songFrom(o: JSONObject) = SongEntity(
        id = o.getString("id"),
        sourceId = o.getString("sourceId"),
        source = SourceType.valueOf(o.getString("source")),
        title = o.optString("title"),
        artistName = o.optString("artistName"),
        albumTitle = o.optStringOrNull("albumTitle"),
        thumbnailUrl = o.optStringOrNull("thumbnailUrl"),
        durationMs = o.optLong("durationMs"),
        maxQuality = runCatching { AudioQuality.valueOf(o.getString("maxQuality")) }.getOrDefault(AudioQuality.HIGH),
        liked = o.optBoolean("liked"),
        likedAt = if (o.has("likedAt") && !o.isNull("likedAt")) o.getLong("likedAt") else null,
        addedAt = o.optLong("addedAt", System.currentTimeMillis()),
    )

    private fun PlayEventEntity.toJson() = JSONObject()
        .put("songId", songId).put("title", title).put("artistName", artistName)
        .put("albumTitle", albumTitle).put("thumbnailUrl", thumbnailUrl).put("source", source.name)
        .put("sourceId", sourceId).put("maxQuality", maxQuality.name).put("durationMs", durationMs)
        .put("playedAt", playedAt)

    private fun playFrom(o: JSONObject) = PlayEventEntity(
        songId = o.getString("songId"),
        title = o.optString("title"),
        artistName = o.optString("artistName"),
        albumTitle = o.optStringOrNull("albumTitle"),
        thumbnailUrl = o.optStringOrNull("thumbnailUrl"),
        source = SourceType.valueOf(o.getString("source")),
        sourceId = o.getString("sourceId"),
        maxQuality = runCatching { AudioQuality.valueOf(o.getString("maxQuality")) }.getOrDefault(AudioQuality.HIGH),
        durationMs = o.optLong("durationMs"),
        playedAt = o.getLong("playedAt"),
    )

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    companion object {
        const val FORMAT = "tuned-backup"

        /** Suggested file name, e.g. Tuned-backup-2026-12-18.json */
        fun fileName(): String =
            "Tuned-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json"
    }
}
