package com.tunedplus.music.ui.screens.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.data.db.PlaylistEntity
import com.tunedplus.music.data.db.PlaylistSummary
import com.tunedplus.music.data.repository.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Playlists for the Library list and the "Add to playlist" sheet. */
@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val repo: PlaylistRepository,
) : ViewModel() {
    val playlists: StateFlow<List<PlaylistSummary>> = repo.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun create(name: String, then: (Long) -> Unit = {}) {
        viewModelScope.launch { then(repo.create(name)) }
    }

    fun add(playlistId: Long, track: Track) {
        viewModelScope.launch { repo.add(playlistId, track) }
    }

    fun createAndAdd(name: String, track: Track) {
        viewModelScope.launch { repo.add(repo.create(name), track) }
    }
}

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: PlaylistRepository,
) : ViewModel() {
    val id: Long = savedState.get<String>("id")?.toLongOrNull() ?: -1L

    val playlist: StateFlow<PlaylistEntity?> = repo.playlist(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val tracks: StateFlow<List<Track>> = repo.tracks(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun rename(name: String) { viewModelScope.launch { repo.rename(id, name) } }
    fun delete() { viewModelScope.launch { repo.delete(id) } }
    fun remove(track: Track) { viewModelScope.launch { repo.remove(id, track.id) } }
}
