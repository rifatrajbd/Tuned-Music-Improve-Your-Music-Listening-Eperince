package com.tunedplus.music.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.tunedplus.music.data.repository.MusicRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The data-source stack shared by the player and the offline cacher.
 *
 * Queue items carry tuned://track?id=… URIs; the real stream is looked up only when the data is
 * actually needed. The cache sits outside the resolver, so it is keyed by the stable tuned://
 * URI: a fully cached song plays with no network lookup at all, even offline.
 */
@OptIn(UnstableApi::class)
@Singleton
class MediaDataSources @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient,
    val cache: SimpleCache,
    private val repository: MusicRepository,
    private val queueStore: PlaybackQueueStore,
    private val effects: PlaybackEffects,
) {
    private val upstream = OkHttpDataSource.Factory(okHttpClient)

    private val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(context, upstream)) { spec ->
        resolveSpec(spec)
    }

    val cacheFactory: CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(resolving)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** True when the whole song is in the cache, so it plays without a connection. */
    fun isFullyCached(trackId: String): Boolean {
        val key = PlaybackQueueStore.uriFor(trackId).toString()
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length != C.LENGTH_UNSET.toLong() && length > 0 && cache.isCached(key, 0, length)
    }

    private fun resolveSpec(spec: DataSpec): DataSpec {
        val id = PlaybackQueueStore.idFrom(spec.uri) ?: return spec
        try {
            runBlocking { repository.localPath(id) }?.let { path ->
                return spec.withUri(android.net.Uri.parse("file://$path"))
            }
            val track = queueStore.track(id) ?: throw IOException("Unknown track $id")
            val stream = queueStore.cachedStream(id)
                ?: runBlocking { repository.resolveStream(track, effects.streamQuality()) }
                    .also { queueStore.putStream(id, it) }
            val resolved = spec.withUri(android.net.Uri.parse(stream.url))
            return if (stream.headers.isEmpty()) resolved else resolved.withAdditionalHeaders(stream.headers)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Couldn't resolve a stream for $id", e)
        }
    }
}
