package com.tunedplus.music.ui.screens.detail

import com.tunedplus.music.ui.components.rememberArtworkUrl
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.ErrorState
import com.tunedplus.music.ui.components.LoadingState
import com.tunedplus.music.ui.components.TrackRow

/** Shared detail screen for an artist (round art) or an album (square art). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    isArtist: Boolean,
    onPlay: (Track, List<Track>) -> Unit,
    onBack: () -> Unit,
    viewModel: DetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(if (isArtist) "Artist" else "Album") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Symbols.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        when (val s = state) {
            is UiState.Loading -> Box(Modifier.fillMaxSize().padding(padding)) { LoadingState() }
            is UiState.Empty -> EmptyState(title = "Nothing found", subtitle = viewModel.title, modifier = Modifier.padding(padding))
            is UiState.Error -> ErrorState(s.message, onRetry = viewModel::load, modifier = Modifier.padding(padding))
            is UiState.Success -> {
                val tracks = s.data
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(
                                model = rememberArtworkUrl(tracks.firstOrNull()),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(180.dp).clip(if (isArtist) CircleShape else RoundedCornerShape(20.dp)),
                            )
                            Text(
                                viewModel.title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                            Text("${tracks.size} ${if (tracks.size == 1) "song" else "songs"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            androidx.compose.foundation.layout.Row(
                                Modifier.padding(top = 16.dp),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                            ) {
                                Button(onClick = { tracks.firstOrNull()?.let { onPlay(it, tracks) } }) {
                                    Icon(Symbols.PlayArrow, contentDescription = null, size = ButtonDefaults.IconSize, modifier = Modifier.padding(end = ButtonDefaults.IconSpacing)); Text("Play")
                                }
                                FilledTonalButton(onClick = { tracks.shuffled().let { s2 -> s2.firstOrNull()?.let { onPlay(it, s2) } } }) {
                                    Icon(Symbols.Shuffle, contentDescription = null, size = ButtonDefaults.IconSize, modifier = Modifier.padding(end = ButtonDefaults.IconSpacing)); Text("Shuffle")
                                }
                            }
                        }
                    }
                    items(tracks, key = { it.id }) { track -> TrackRow(track = track, onClick = { onPlay(track, tracks) }) }
                }
            }
        }
    }
}
