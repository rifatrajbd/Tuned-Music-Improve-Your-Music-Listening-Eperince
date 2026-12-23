package com.tunedplus.music.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.playback.PlayerConnection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playerConnection: PlayerConnection,
    private val repository: MusicRepository,
    networkMonitor: com.tunedplus.music.core.NetworkMonitor,
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
    val currentTrack: StateFlow<Track?> = playerConnection.currentTrack
    val isPlaying: StateFlow<Boolean> = playerConnection.isPlaying
    val hasNext: StateFlow<Boolean> = playerConnection.hasNext
    val hasPrevious: StateFlow<Boolean> = playerConnection.hasPrevious
    val positionMs: StateFlow<Long> = playerConnection.positionMs
    val clock = playerConnection.clock
    val repeatMode: StateFlow<Int> = playerConnection.repeatMode
    val sleepTimerEndMs: StateFlow<Long?> = playerConnection.sleepTimerEndMs
    val queue: StateFlow<List<Track>> = playerConnection.queueFlow
    val currentIndex: StateFlow<Int> = playerConnection.currentIndex
    val loadingMore: StateFlow<Boolean> = playerConnection.loadingMore
    val playbackErrors: kotlinx.coroutines.flow.SharedFlow<String> = playerConnection.errors
    val downloadsInProgress: kotlinx.coroutines.flow.Flow<Set<String>> = repository.downloadsInProgress

    fun isLiked(track: Track) = repository.isLiked(track.id)
    fun isDownloaded(track: Track) = repository.isDownloaded(track.id)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val currentIsLiked: StateFlow<Boolean> = currentTrack
        .flatMapLatest { track -> track?.let { repository.isLiked(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val currentIsDownloaded: StateFlow<Boolean> = currentTrack
        .flatMapLatest { track -> track?.let { repository.isDownloaded(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val currentIsDownloading: StateFlow<Boolean> = kotlinx.coroutines.flow.combine(
        currentTrack, repository.downloadsInProgress,
    ) { track, inProgress -> track != null && track.id in inProgress }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        playerConnection.connect()
    }

    fun streamDetails() = playerConnection.streamDetails()

    /** Play [track] within [queue] (an album, liked songs…); radio continues after it ends. */
    fun play(track: Track, queue: List<Track> = listOf(track)) {
        val start = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        playerConnection.setQueue(queue, start)
    }

    /** Play [track] followed by an endless radio of songs with the same vibe. */
    fun startRadio(track: Track) = playerConnection.startRadio(track)
    fun playNext(track: Track) = playerConnection.playNext(track)
    fun addToQueue(track: Track) = playerConnection.addToQueue(track)

    fun togglePlayPause() = playerConnection.togglePlayPause()
    fun next() = playerConnection.next()
    fun previous() = playerConnection.previous()
    fun seekTo(ms: Long) = playerConnection.seekTo(ms)
    fun cycleRepeatMode() = playerConnection.cycleRepeatMode()
    fun setSleepTimer(minutes: Int) = playerConnection.setSleepTimer(minutes)
    fun jumpTo(index: Int) = playerConnection.jumpTo(index)

    fun toggleLike(track: Track) { viewModelScope.launch { repository.toggleLike(track) } }
    fun toggleDownload(track: Track) { viewModelScope.launch { repository.toggleDownload(track) } }

    fun toggleLikeCurrent() { currentTrack.value?.let { toggleLike(it) } }
    fun toggleDownloadCurrent() { currentTrack.value?.let { toggleDownload(it) } }
}
