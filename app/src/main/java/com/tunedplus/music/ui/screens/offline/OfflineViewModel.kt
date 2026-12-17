package com.tunedplus.music.ui.screens.offline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.source.LocalMusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class OfflineViewModel @Inject constructor(
    repository: MusicRepository,
    localSource: LocalMusicSource,
) : ViewModel() {

    val downloads: StateFlow<List<Track>> = repository.downloadedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localTracks: StateFlow<List<Track>> = localSource.tracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
