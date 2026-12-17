package com.tunedplus.music.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.HomeSection
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.home.HomeFeedRepository
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val feed: HomeFeedRepository,
    private val settings: SettingsStore,
) : ViewModel() {

    /** Rows stream in as they load; cached rows show instantly on later launches. */
    val state: StateFlow<UiState<List<HomeSection>>> =
        combine(feed.sections, feed.loading) { sections, loading ->
            val s: UiState<List<HomeSection>> = when {
                !sections.isNullOrEmpty() -> UiState.Success(sections)
                loading || sections == null -> UiState.Loading
                else -> UiState.Empty
            }
            s
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState.Loading)

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val gridBig: Boolean get() = settings.settings.value.gridBig

    init { load() }

    /** Shows the cache and refreshes only if it's stale (cheap to call on every visit). */
    fun load() {
        viewModelScope.launch { runCatching { feed.load() } }
    }

    /** Pull-to-refresh: always fetches, and reshuffles the personal rows. */
    fun refresh() {
        _refreshing.value = true
        viewModelScope.launch {
            runCatching { feed.load(force = true) }
            _refreshing.value = false
        }
    }
}
