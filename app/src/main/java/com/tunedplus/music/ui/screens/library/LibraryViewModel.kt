package com.tunedplus.music.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import com.tunedplus.music.data.source.LocalMusicSource
import com.tunedplus.music.data.source.MetadataMatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    repository: MusicRepository,
    private val localSource: LocalMusicSource,
    private val matcher: MetadataMatcher,
    settings: SettingsStore,
    private val playlistRepo: com.tunedplus.music.data.repository.PlaylistRepository,
) : ViewModel() {

    val playlists: StateFlow<List<com.tunedplus.music.data.db.PlaylistSummary>> = playlistRepo.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun createPlaylist(name: String, then: (Long) -> Unit) {
        viewModelScope.launch { then(playlistRepo.create(name)) }
    }

    val likedSongs: StateFlow<List<Track>> = repository.likedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localTracks: StateFlow<List<Track>> = localSource.tracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localSyncEnabled: StateFlow<Boolean> = settings.settings
        .map { it.localSyncEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing
    private val _matching = MutableStateFlow(false)
    val matching: StateFlow<Boolean> = _matching

    /** Scan the device for audio (call after the media permission is granted). */
    // Device music shows up as soon as Library opens, without tapping "Sync" every run.
    init { viewModelScope.launch { localSource.ensureScanned() } }

    fun syncLocal() {
        viewModelScope.launch {
            _syncing.value = true
            runCatching { localSource.scan() }
            _syncing.value = false
        }
    }

    /** Enrich each local track's tags/cover art from the online provider. */
    fun matchMetadata() {
        viewModelScope.launch {
            _matching.value = true
            localSource.tracks.value.forEach { track ->
                val enriched = runCatching { matcher.enrich(track) }.getOrNull()
                if (enriched != null && enriched != track) localSource.applyEnrichment(enriched)
            }
            _matching.value = false
        }
    }
}
