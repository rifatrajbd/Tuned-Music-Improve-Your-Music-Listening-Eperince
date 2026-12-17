package com.tunedplus.music.data.download

import android.content.Context
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.playback.MediaDataSources
import com.tunedplus.music.playback.PlaybackQueueStore
import com.tunedplus.music.data.db.SongDao
import com.tunedplus.music.data.db.SongEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline downloader. It reads the song through the player's own data-source stack (the same
 * stream lookup, headers and ranged requests that make playback work), so a song that plays
 * also downloads, and a song already in the cache is copied from it with no network at all.
 * The file goes to the app's private files dir and the track is flagged downloaded in Room.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Singleton
class DownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    // Lazy: the data sources depend on the repository, which depends on this class.
    private val sources: dagger.Lazy<MediaDataSources>,
    private val queueStore: PlaybackQueueStore,
) {
    private val dir: File by lazy { File(context.filesDir, "downloads").apply { mkdirs() } }

    /** Track ids currently downloading, for in-progress UI. */
    private val _inProgress = MutableStateFlow<Set<String>>(emptySet())
    val inProgress: StateFlow<Set<String>> = _inProgress.asStateFlow()

    suspend fun download(track: Track): Result<Unit> = withContext(Dispatchers.IO) {
        _inProgress.value = _inProgress.value + track.id
        val part = File(dir, "${track.id.sanitize()}.part")
        try {
            queueStore.remember(track)
            val source = sources.get().cacheFactory.createDataSource()
            try {
                source.open(DataSpec(PlaybackQueueStore.uriFor(track.id)))
                part.outputStream().buffered().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = source.read(buf, 0, buf.size)
                        if (n == C.RESULT_END_OF_INPUT) break
                        out.write(buf, 0, n)
                    }
                }
            } finally {
                runCatching { source.close() }
            }
            if (part.length() < 32 * 1024) error("Download was empty")

            val mime = queueStore.cachedStream(track.id)?.mimeType.orEmpty()
            val ext = when {
                "flac" in mime -> "flac"
                "mpeg" in mime -> "mp3"
                "webm" in mime || "opus" in mime -> "webm"
                else -> "m4a" // the player sniffs the real format, the name is cosmetic
            }
            val file = File(dir, "${track.id.sanitize()}.$ext")
            file.delete()
            if (!part.renameTo(file)) error("Couldn't save the file")

            // Ensure the song row exists, then flag it downloaded.
            if (songDao.byId(track.id) == null) songDao.upsert(SongEntity.from(track))
            songDao.setDownloaded(track.id, true, file.absolutePath)
            Result.success(Unit)
        } catch (t: Throwable) {
            part.delete()
            android.util.Log.w("Download", "Couldn't download ${track.title}", t)
            if (t is kotlinx.coroutines.CancellationException) throw t
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(context, "Couldn't download \"${track.title}\"", android.widget.Toast.LENGTH_SHORT).show()
            }
            Result.failure(t)
        } finally {
            _inProgress.value = _inProgress.value - track.id
        }
    }

    suspend fun remove(track: Track) = withContext(Dispatchers.IO) {
        songDao.localPath(track.id)?.let { runCatching { File(it).delete() } }
        songDao.setDownloaded(track.id, false, null)
    }

    private fun String.sanitize() = replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
}
