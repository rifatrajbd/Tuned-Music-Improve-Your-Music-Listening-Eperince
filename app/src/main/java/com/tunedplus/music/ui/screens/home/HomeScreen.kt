package com.tunedplus.music.ui.screens.home

import com.tunedplus.music.ui.components.rememberArtworkUrl
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.HomeSection
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.ErrorState
import com.tunedplus.music.ui.components.LoadingState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onPlay: (Track, List<Track>) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenExplore: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Column(Modifier.fillMaxWidth().nestedScroll(scrollBehavior.nestedScrollConnection)) {
        TopAppBar(
            scrollBehavior = scrollBehavior,
            title = { Text(greeting(), style = MaterialTheme.typography.headlineMediumEmphasized) },
            actions = {
                IconButton(onClick = onOpenExplore) {
                    Icon(Symbols.Explore, contentDescription = "Explore moods and genres")
                }
                FilledTonalIconButton(onClick = onOpenSettings, modifier = Modifier.padding(end = 8.dp)) {
                    Icon(Symbols.Settings, contentDescription = "Settings")
                }
            },
            // The tab wrapper already pads the status bar.
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        // A newer Tuned is out: suggest it until it's installed.
        com.tunedplus.music.ui.components.UpdateBanner(
            viewModel = hiltViewModel(),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            when (val s = state) {
                is UiState.Loading -> LoadingState()
                is UiState.Empty -> androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
                    // Keep it scrollable so pull-to-refresh works even when empty.
                    item {
                        EmptyState(
                            title = "Your feed is warming up",
                            subtitle = "Pull down to refresh, or configure a source in Settings.",
                            modifier = Modifier.fillParentMaxSize(),
                        )
                    }
                }
                is UiState.Error -> ErrorState(s.message, onRetry = { viewModel.load() })
                is UiState.Success -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                ) {
                    val cell = if (viewModel.gridBig) 180.dp else 148.dp
                    // Index in the key: two sections with the same title would otherwise crash.
                    itemsIndexed(s.data, key = { i, sec -> "${i}_${sec.title}" }) { i, section ->
                        // The first row is the hero: a Material 3 multi-browse carousel.
                        if (i == 0) HeroRow(section, onPlay) else HomeRow(section, onPlay, cell)
                    }
                }
            }
        }
    }
}

private fun greeting(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Late night tunes"
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLargeEmphasized,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 12.dp),
    )
}

/** Large carousel tiles with the title over a scrim, like Pixel's media and Play surfaces. */
@Composable
private fun HeroRow(section: HomeSection, onPlay: (Track, List<Track>) -> Unit) {
    SectionTitle(section.title)
    val tracks = section.tracks
    val state = rememberCarouselState { tracks.size }
    HorizontalMultiBrowseCarousel(
        state = state,
        preferredItemWidth = 240.dp,
        itemSpacing = 8.dp,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().height(240.dp),
    ) { index ->
        val track = tracks[index]
        Box(
            Modifier
                .fillMaxSize()
                .maskClip(MaterialTheme.shapes.extraLarge)
                .clickable { onPlay(track, tracks) },
        ) {
            AsyncImage(
                model = rememberArtworkUrl(track),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0.55f to androidx.compose.ui.graphics.Color.Transparent,
                            1f to androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.7f),
                        ),
                    ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = androidx.compose.ui.graphics.Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artistName,
                    style = MaterialTheme.typography.bodySmall,
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HomeRow(section: HomeSection, onPlay: (Track, List<Track>) -> Unit, cell: androidx.compose.ui.unit.Dp) {
    SectionTitle(section.title)
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(section.tracks, key = { i, t -> "${i}_${t.id}" }) { _, track ->
            // Borderless tile: rounded artwork with two lines of text below, as in Pixel apps.
            Column(
                Modifier
                    .width(cell)
                    .clip(MaterialTheme.shapes.large)
                    .clickable { onPlay(track, section.tracks) },
            ) {
                AsyncImage(
                    model = rememberArtworkUrl(track),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(cell)
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
                )
                Text(
                    track.artistName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                )
            }
        }
    }
}
