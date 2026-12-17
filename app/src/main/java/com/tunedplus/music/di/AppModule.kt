package com.tunedplus.music.di

import android.content.Context
import com.tunedplus.music.core.config.RemoteConfigRepository
import com.tunedplus.music.data.db.PlaylistDao
import com.tunedplus.music.data.db.SongDao
import com.tunedplus.music.data.db.TunedDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(HttpLoggingInterceptor().apply {
            // Log only in debug: release logging burns CPU (and battery) on every request.
            level = if (com.tunedplus.music.BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC
            else HttpLoggingInterceptor.Level.NONE
        })
        // A realistic UA reduces trivial blocking by the reverse-engineered backends.
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Tuned/0.1 (Android)")
                    .build()
            )
        }
        .build()

    @Provides @Singleton @Named("remoteConfigUrl")
    fun remoteConfigUrl(): String = RemoteConfigRepository.CONFIG_URL

    @Provides @Singleton
    fun database(@ApplicationContext ctx: Context): TunedDatabase = TunedDatabase.build(ctx)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Provides @Singleton
    fun mediaCache(
        @ApplicationContext ctx: Context,
        settings: com.tunedplus.music.data.settings.SettingsStore,
    ): androidx.media3.datasource.cache.SimpleCache {
        val dir = java.io.File(ctx.cacheDir, "media")
        val maxMb = settings.settings.value.maxCacheMb
        val evictor = if (maxMb <= 0)
            androidx.media3.datasource.cache.NoOpCacheEvictor()
        else
            androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(maxMb * 1024L * 1024L)
        return androidx.media3.datasource.cache.SimpleCache(
            dir, evictor, androidx.media3.database.StandaloneDatabaseProvider(ctx),
        )
    }

    @Provides fun songDao(db: TunedDatabase): SongDao = db.songDao()
    @Provides fun lyricsDao(db: TunedDatabase): com.tunedplus.music.data.db.LyricsDao = db.lyricsDao()
    @Provides fun playlistDao(db: TunedDatabase): PlaylistDao = db.playlistDao()
    @Provides fun historyDao(db: TunedDatabase): com.tunedplus.music.data.db.HistoryDao = db.historyDao()
}
