package com.tunedplus.music.playback

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import com.tunedplus.music.core.NetworkMonitor
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.db.HistoryDao
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Smart offline: on Wi-Fi, quietly caches your most recent liked songs and recently played songs
 * into the player's cache, so they keep playing with no connection. No files to manage; it's the
 * same cache the player uses, keyed by song, so a cached song never needs the network.
 */
@OptIn(UnstableApi::class)
@Singleton
class OfflineCacher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sources: MediaDataSources,
    private val queueStore: PlaybackQueueStore,
    private val repository: MusicRepository,
    private val historyDao: HistoryDao,
    private val settings: SettingsStore,
    private val network: NetworkMonitor,
    private val effects: PlaybackEffects,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _ready = MutableStateFlow<Set<String>>(emptySet())
    /** Ids of songs that are fully cached and so play offline. */
    val ready: StateFlow<Set<String>> = _ready
    private val failed = HashSet<String>()
    private var started = false

    @kotlinx.coroutines.FlowPreview
    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(
                settings.settings.map { it.autoOffline to it.maxCacheMb },
                network.isOnline,
                repository.likedSongs,
                historyDao.recentlyPlayed().map { list -> list.map { it.toTrack() } },
                effects.busy,
            ) { (enabled, maxMb), online, liked, recent, busy -> Plan(enabled && !busy, maxMb, online, liked, recent) }
                .debounce(3_000)
                .collectLatest { plan -> run(plan) }
        }
    }

    private data class Plan(
        val enabled: Boolean,
        val maxCacheMb: Int,
        val online: Boolean,
        val liked: List<Track>,
        val recent: List<Track>,
    )

    private suspend fun run(plan: Plan) {
        // Most recent liked first, then the songs you've been playing.
        val budget = if (plan.maxCacheMb <= 0) MAX_SONGS
        else ((plan.maxCacheMb * 0.4) / AVG_SONG_MB).toInt().coerceIn(0, MAX_SONGS)
        val wanted = (plan.liked.take(LIKED) + plan.recent.take(RECENT))
            .filter { it.source != SourceType.LOCAL }
            .distinctBy { it.id }
            .take(budget)

        _ready.value = withContext(Dispatchers.IO) {
            (plan.liked + plan.recent).map { it.id }.filter { sources.isFullyCached(it) }.toSet()
        }
        if (!plan.enabled || !plan.online || isMetered()) return

        for (track in wanted) {
            coroutineContextActive()
            if (track.id in failed || track.id in _ready.value) continue
            if (repository.localPath(track.id) != null) continue // already downloaded
            if (isMetered()) return
            val ok = cache(track)
            if (ok) _ready.value = _ready.value + track.id else failed += track.id
            delay(1_500) // be gentle with the providers
        }
    }

    private suspend fun coroutineContextActive() = kotlin.coroutines.coroutineContext.ensureActive()

    private suspend fun cache(track: Track): Boolean = withContext(Dispatchers.IO) {
        queueStore.remember(track)
        val writer = CacheWriter(
            sources.cacheFactory.createDataSource(),
            DataSpec(PlaybackQueueStore.uriFor(track.id)),
            null,
            null,
        )
        // writer.cache() blocks, so coroutine cancellation alone can't stop it: run it in a child
        // and cancel the writer itself the moment playback starts, Wi-Fi drops or the plan changes.
        val copy = async { runCatching { writer.cache() } }
        val result = try {
            copy.await()
        } catch (e: CancellationException) {
            writer.cancel()
            throw e
        }
        result.onFailure { Log.w(TAG, "Couldn't cache ${track.title}: ${it.message}") }
            .isSuccess && sources.isFullyCached(track.id)
    }

    private fun isMetered(): Boolean = runCatching {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(true)

    companion object {
        private const val TAG = "OfflineCacher"
        private const val LIKED = 50
        private const val RECENT = 30
        private const val MAX_SONGS = 80
        private const val AVG_SONG_MB = 8.0
    }
}
