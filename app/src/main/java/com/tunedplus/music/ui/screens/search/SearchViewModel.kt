package com.tunedplus.music.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: MusicRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _state = MutableStateFlow<UiState<SearchResults>>(UiState.Empty)
    val state: StateFlow<UiState<SearchResults>> = _state.asStateFlow()

    private var searchJob: Job? = null

    fun onQueryChange(value: String) {
        _query.value = value
        searchJob?.cancel()
        if (value.isBlank()) {
            _state.value = UiState.Empty
            return
        }
        searchJob = viewModelScope.launch {
            delay(350) // debounce
            _state.value = UiState.Loading
            // A newer keystroke cancels this search: that is not an error, so don't show one.
            val results = try {
                repository.search(value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Search failed", e)
                return@launch
            }
            _state.value = if (results.tracks.isEmpty()) UiState.Empty else UiState.Success(results)
        }
    }

    fun retry() = onQueryChange(_query.value)
}
