package com.tunedplus.music.ui.screens.search

import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.R
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.ErrorState
import com.tunedplus.music.ui.components.LoadingState
import com.tunedplus.music.ui.components.TrackRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onPlay: (Track, List<Track>) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) } // 0 = All, 1 = Songs
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize()) {
        Text(
            "Search",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        )
        // Material 3 search bar (collapsed form): a full-pill field on surfaceContainerHigh.
        Surface(
            shape = SearchBarDefaults.inputFieldShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = viewModel::onQueryChange,
                onSearch = { keyboard?.hide() },
                expanded = false,
                onExpandedChange = {},
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Symbols.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChange("") }) {
                            Icon(Symbols.Close, contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (state is UiState.Success) {
            // Filter chips (M3's pattern for narrowing results) instead of a tab row.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("All", "Songs").forEachIndexed { i, label ->
                    FilterChip(
                        selected = tab == i,
                        onClick = { tab = i },
                        label = { Text(label) },
                        leadingIcon = if (tab == i) {
                            { Icon(Symbols.Check, contentDescription = null, size = FilterChipDefaults.IconSize) }
                        } else null,
                    )
                }
            }
        }

        when (val s = state) {
            is UiState.Empty -> EmptyState(
                title = stringResource(R.string.search_empty),
                subtitle = "Find songs, artists and albums",
                icon = Symbols.Search,
            )
            is UiState.Loading -> LoadingState()
            is UiState.Error -> ErrorState(s.message, onRetry = viewModel::retry)
            is UiState.Success -> {
                // "Songs" = original audio providers first; "Videos" = YouTube-to-music.
                val songs = s.data.tracks.filter { it.source != SourceType.YOUTUBE_MUSIC }
                val videos = s.data.tracks.filter { it.source == SourceType.YOUTUBE_MUSIC }
                val all = songs + videos

                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                ) {
                    if (tab == 1) {
                        // Songs tab — original audio only, never YouTube videos.
                        section("Songs", songs, onPlay, songs)
                        if (songs.isEmpty()) item {
                            EmptyState(title = "No songs found", subtitle = "Try the All tab for more results.")
                        }
                    } else {
                        // All tab — Songs first, then Videos.
                        section("Songs", songs, onPlay, all)
                        section("Videos", videos, onPlay, all)
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: String,
    tracks: List<Track>,
    onPlay: (Track, List<Track>) -> Unit,
    queue: List<Track>,
) {
    if (tracks.isEmpty()) return
    item(key = "hdr_$title") {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    items(tracks, key = { "${title}_${it.id}" }) { track ->
        TrackRow(track = track, onClick = { onPlay(track, queue) })
    }
}
