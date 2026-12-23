package com.tunedplus.music.ui.screens.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs both the Artist and Album detail screens. An album lists its real songs; an artist page
 * is built by searching for the artist's name.
 */
@HiltViewModel
class DetailViewModel @Inject constructor(
    private val repository: MusicRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val title: String = savedStateHandle.get<String>("name").orEmpty() // already decoded by navigation

    /** Set for albums only. */
    private val albumArtist: String? = savedStateHandle["artist"]
    private val albumId: String? = savedStateHandle["id"]

    private val _state = MutableStateFlow<UiState<List<Track>>>(UiState.Loading)
    val state: StateFlow<UiState<List<Track>>> = _state.asStateFlow()

    init { load() }

    fun load() {
        _state.value = UiState.Loading
        viewModelScope.launch {
            runCatching {
                if (albumArtist != null) repository.albumTracks(title, albumArtist, albumId)
                else repository.search(title).tracks
            }
                .onSuccess { tracks -> _state.value = if (tracks.isEmpty()) UiState.Empty else UiState.Success(tracks) }
                .onFailure { _state.value = UiState.Error(it.message ?: "Couldn't load", it) }
        }
    }
}
