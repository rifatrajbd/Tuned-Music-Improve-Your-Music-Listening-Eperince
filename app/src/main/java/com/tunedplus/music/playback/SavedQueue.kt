package com.tunedplus.music.playback

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The queue on disk, for "Persistent queue". Songs and position are separate files: the position
 * is saved every few seconds, and shouldn't rewrite the whole queue each time.
 */
@Singleton
class SavedQueue @Inject constructor(@ApplicationContext context: Context) {

    data class Snapshot(val tracks: List<Track>, val radio: Boolean, val index: Int, val positionMs: Long)

    private val songsFile = AtomicFile(File(context.filesDir, "queue.json"))
    private val positionFile = AtomicFile(File(context.filesDir, "queue_position.json"))
    private val mutex = Mutex()

    /** What [songsFile] holds, to skip rewriting it when only the position moved. */
    private var written: Pair<List<Track>, Boolean>? = null

    suspend fun save(s: Snapshot) {
        onDisk { write(s) }
    }

    private fun write(s: Snapshot) {
        val songs = s.tracks to s.radio
        if (written != songs) {
            val list = JSONArray().apply { s.tracks.forEach { put(it.toJson()) } }
            songsFile.write(JSONObject().put("radio", s.radio).put("tracks", list))
            written = songs
        }
        positionFile.write(
            JSONObject().put("index", s.index).put("id", s.tracks[s.index].id).put("positionMs", s.positionMs)
        )
    }

    suspend fun load(): Snapshot? = onDisk<Snapshot?> {
        if (!songsFile.baseFile.exists()) return@onDisk null
        val root = JSONObject(songsFile.readFully().decodeToString())
        val list = root.getJSONArray("tracks")
        val tracks = (0 until list.length()).mapNotNull { i -> runCatching { list.getJSONObject(i).toTrack() }.getOrNull() }
        if (tracks.isEmpty()) return@onDisk null
        val at = runCatching { JSONObject(positionFile.readFully().decodeToString()) }.getOrNull()
        val id = at?.optString("id")
        val savedIndex = at?.optInt("index") ?: 0
        // The two files can disagree if the app died between writes: trust the song id.
        val index = if (tracks.getOrNull(savedIndex)?.id == id) savedIndex else tracks.indexOfFirst { it.id == id }
        Snapshot(
            tracks = tracks,
            radio = root.optBoolean("radio"),
            index = index.coerceAtLeast(0),
            positionMs = if (index >= 0) at?.optLong("positionMs") ?: 0L else 0L,
        )
    }

    suspend fun clear() {
        onDisk { written = null; songsFile.delete(); positionFile.delete() }
    }

    private suspend fun <T> onDisk(block: () -> T): T? = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching(block).onFailure { Log.w("SavedQueue", "queue file: ${it.message}") }.getOrNull()
        }
    }

    private fun AtomicFile.write(json: JSONObject) {
        val out = startWrite()
        try {
            out.write(json.toString().toByteArray())
            finishWrite(out)
        } catch (e: java.io.IOException) {
            failWrite(out)
            throw e
        }
    }

    private fun Track.toJson() = JSONObject()
        .put("id", id).put("sourceId", sourceId).put("source", source.name)
        .put("title", title).put("artistName", artistName).put("albumTitle", albumTitle)
        .put("thumbnailUrl", thumbnailUrl).put("durationMs", durationMs)
        .put("maxQuality", maxQuality.name).put("explicit", explicit)

    private fun JSONObject.toTrack() = Track(
        id = getString("id"),
        sourceId = getString("sourceId"),
        source = SourceType.valueOf(getString("source")),
        title = getString("title"),
        artistName = getString("artistName"),
        albumTitle = if (has("albumTitle")) getString("albumTitle") else null,
        thumbnailUrl = if (has("thumbnailUrl")) getString("thumbnailUrl") else null,
        durationMs = optLong("durationMs"),
        maxQuality = AudioQuality.valueOf(getString("maxQuality")),
        explicit = optBoolean("explicit"),
    )
}
