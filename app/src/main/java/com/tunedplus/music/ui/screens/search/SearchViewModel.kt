package com.tunedplus.music.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.search.SearchHistory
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
    private val history: SearchHistory,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Empty means nothing was typed, or, with a query, that nothing was found. */
    private val _state = MutableStateFlow<UiState<SearchResults>>(UiState.Empty)
    val state: StateFlow<UiState<SearchResults>> = _state.asStateFlow()

    val recent: StateFlow<List<String>> = history.recent
    fun removeRecent(query: String) = history.remove(query)
    fun clearRecent() = history.clear()

    /** Remember the current search once it's clearly one: submitted, or a result was opened. */
    fun rememberQuery() = history.add(_query.value)

    /** Search for one of the recent searches again. */
    fun searchAgain(query: String) { history.add(query); onQueryChange(query) }

    private var searchJob: Job? = null

    fun onQueryChange(value: String) {
        _query.value = value
        searchJob?.cancel()
        if (value.isBlank()) {
            _state.value = UiState.Empty
            return
        }
        // Keep showing earlier results while typing, but never "no results" for a new query.
        if (_state.value !is UiState.Success) _state.value = UiState.Loading
        searchJob = viewModelScope.launch {
            delay(350) // debounce
            _state.value = UiState.Loading
            // A newer keystroke cancels this search: that is not an error, so don't show one.
            val results = try {
                repository.searchEverything(value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Search failed", e)
                return@launch
            }
            val nothing = results.tracks.isEmpty() && results.albums.isEmpty() && results.artists.isEmpty()
            _state.value = if (nothing) UiState.Empty else UiState.Success(results)
        }
    }

    fun retry() = onQueryChange(_query.value)
}
