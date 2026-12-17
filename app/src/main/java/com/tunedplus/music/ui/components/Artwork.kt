package com.tunedplus.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.artwork.ArtworkResolver
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ArtworkEntryPoint {
    fun artworkResolver(): ArtworkResolver
}

/**
 * The cover to show for [track]. For YouTube videos that's the song's real album cover once
 * it's found (a bar-free video frame until then); for every other source, its own thumbnail.
 */
@Composable
fun rememberArtworkUrl(track: Track?): String? {
    if (track == null) return null
    val context = LocalContext.current.applicationContext
    val resolver = remember {
        EntryPointAccessors.fromApplication(context, ArtworkEntryPoint::class.java).artworkResolver()
    }
    if (!resolver.needsLookup(track)) return track.thumbnailUrl
    var url by remember(track.id) { mutableStateOf(resolver.cached(track) ?: resolver.instantFallback(track)) }
    LaunchedEffect(track.id) {
        if (resolver.cached(track) == null) resolver.resolve(track)?.let { url = it }
    }
    return url
}
