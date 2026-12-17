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
    cacher: com.tunedplus.music.playback.OfflineCacher,
    historyDao: com.tunedplus.music.data.db.HistoryDao,
) : ViewModel() {

    /** Liked and recently played songs that are fully cached, so they play offline. */
    val readyOffline: StateFlow<List<Track>> = kotlinx.coroutines.flow.combine(
        repository.likedSongs,
        historyDao.recentlyPlayed(),
        cacher.ready,
    ) { liked, recent, ready ->
        (liked + recent.map { it.toTrack() }).distinctBy { it.id }.filter { it.id in ready }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<Track>> = repository.downloadedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localTracks: StateFlow<List<Track>> = localSource.tracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
