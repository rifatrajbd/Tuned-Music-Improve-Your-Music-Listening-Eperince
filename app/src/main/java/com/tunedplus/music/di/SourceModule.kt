package com.tunedplus.music.di

import com.tunedplus.music.core.config.RemoteConfigRepository
import com.tunedplus.music.core.source.MusicSource
import com.tunedplus.music.data.source.AmazonMusicSource
import com.tunedplus.music.data.source.AppleMusicSource
import com.tunedplus.music.data.source.JioSaavnSource
import com.tunedplus.music.data.source.QobuzSource
import com.tunedplus.music.data.source.TidalSource
import com.tunedplus.music.data.source.YouTubeSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Registers every [MusicSource] into a single Set that [SourceResolver] consumes. Adding a new
 * source later = add one line here. The three squid.wtf-backed sources (Qobuz/Tidal/Amazon)
 * share the OkHttpClient + config; YouTube uses NewPipeExtractor; JioSaavn is the fallback.
 */
@Module
@InstallIn(SingletonComponent::class)
object SourceModule {

    @Provides @Singleton @ElementsIntoSet
    fun provideSources(
        client: OkHttpClient,
        json: Json,
        config: RemoteConfigRepository,
        settings: com.tunedplus.music.data.settings.SettingsStore,
        youtube: YouTubeSource,
        apple: AppleMusicSource,
        jiosaavn: JioSaavnSource,
        spotify: com.tunedplus.music.data.source.SpotifySource,
        local: com.tunedplus.music.data.source.LocalMusicSource,
    ): Set<@JvmSuppressWildcards MusicSource> = setOf(
        // Lossless trio on one self-hosted squid.wtf backend (off until configured)
        QobuzSource(client, json, config, settings),
        TidalSource(client, json, config, settings),
        AmazonMusicSource(client, json, config, settings),
        // YouTube Music (NewPipeExtractor client-spoof) + Apple + reliable JioSaavn fallback
        youtube,
        apple,
        jiosaavn,
        // Spotify = metadata/home only; playback fails over to a real audio source
        spotify,
        // On-device music (enabled via Settings)
        local,
    )
}
