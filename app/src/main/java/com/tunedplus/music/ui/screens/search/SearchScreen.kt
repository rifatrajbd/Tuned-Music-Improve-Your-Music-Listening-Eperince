package com.tunedplus.music.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.R
import com.tunedplus.music.core.model.Album
import com.tunedplus.music.core.model.Artist
import com.tunedplus.music.core.model.SearchResults
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.ErrorState
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.LoadingState
import com.tunedplus.music.ui.components.Symbol
import com.tunedplus.music.ui.components.Symbols
import com.tunedplus.music.ui.components.TrackRow
import com.tunedplus.music.ui.screens.explore.ExploreViewModel

private enum class Filter(val label: String) { ALL("All"), SONGS("Songs"), ALBUMS("Albums"), ARTISTS("Artists") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onPlay: (Track, List<Track>) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenMood: (String) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    val keyboard = LocalSoftwareKeyboardController.current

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
                onSearch = { viewModel.rememberQuery(); keyboard?.hide() },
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

        when (val s = state) {
            is UiState.Empty -> if (query.isBlank()) {
                SearchStart(
                    recent = recent,
                    onSearch = { viewModel.searchAgain(it); keyboard?.hide() },
                    onRemove = viewModel::removeRecent,
                    onClear = viewModel::clearRecent,
                    onOpenMood = onOpenMood,
                )
            } else {
                EmptyState(
                    title = "No results for \"${query.trim()}\"",
                    subtitle = "Check the spelling and your connection, or try fewer words.",
                    icon = Symbols.Search,
                )
            }
            is UiState.Loading -> LoadingState()
            is UiState.Error -> ErrorState(s.message, onRetry = viewModel::retry)
            is UiState.Success -> Results(
                results = s.data,
                filter = filter,
                onFilter = { filter = it },
                onPlay = { track, queue -> viewModel.rememberQuery(); onPlay(track, queue) },
                onOpenArtist = { viewModel.rememberQuery(); onOpenArtist(it) },
                onOpenAlbum = { viewModel.rememberQuery(); onOpenAlbum(it) },
            )
        }
    }
}

// ---------------- before typing ----------------

/** Recent searches, then mood tiles to browse. */
@Composable
private fun SearchStart(
    recent: List<String>,
    onSearch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onOpenMood: (String) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (recent.isNotEmpty()) {
            item(key = "recent_header") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Recent searches", style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClear) { Text("Clear all") }
                }
            }
            items(recent, key = { "recent_$it" }) { q ->
                ListItem(
                    headlineContent = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Icon(Symbols.History, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = { onRemove(q) }) {
                            Icon(Symbols.Close, contentDescription = "Remove $q from recent searches", size = 20.dp)
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .clip(MaterialTheme.shapes.large)
                        .clickable(role = Role.Button) { onSearch(q) },
                )
            }
        }
        item(key = "moods_header") {
            Text(
                "Browse moods and genres",
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
            )
        }
        items(ExploreViewModel.CATEGORIES.map { it.first }.withIndex().chunked(2), key = { "moods_${it.first().index}" }) { pair ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { (i, mood) ->
                    MoodTile(mood, MOOD_COLORS[i % MOOD_COLORS.size], Modifier.weight(1f)) { onOpenMood(mood) }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** Deep enough for white text in both light and dark theme. */
private val MOOD_COLORS = listOf(
    Color(0xFFB3265E), Color(0xFF8A3FC0), Color(0xFF2F6B4F), Color(0xFFB23A1E),
    Color(0xFF1F6A8C), Color(0xFFA34A00), Color(0xFFC02942), Color(0xFF3B55B5),
    Color(0xFF9C2C8E), Color(0xFF40567A), Color(0xFF5E6B12), Color(0xFF7A4A2B),
)

@Composable
private fun MoodTile(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = color,
        contentColor = Color.White,
        modifier = modifier.height(88.dp),
    ) {
        Box(Modifier.fillMaxSize()) {
            Icon(
                Symbols.MusicNote,
                contentDescription = null,
                size = 72.dp,
                filled = true,
                tint = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 12.dp).rotate(18f),
            )
            Text(
                label,
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
            )
        }
    }
}

// ---------------- results ----------------

@Composable
private fun Results(
    results: SearchResults,
    filter: Filter,
    onFilter: (Filter) -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (Album) -> Unit,
) {
    // Filter chips (M3's pattern for narrowing results) instead of a tab row.
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Filter.entries.forEach { f ->
            FilterChip(
                selected = filter == f,
                onClick = { onFilter(f) },
                label = { Text(f.label) },
                leadingIcon = if (filter == f) {
                    { Icon(Symbols.Check, contentDescription = null, size = FilterChipDefaults.IconSize) }
                } else null,
            )
        }
    }

    // "Songs" = original audio providers first; "Videos" = YouTube-to-music.
    val (videos, songs) = results.tracks.partition { it.source == SourceType.YOUTUBE_MUSIC }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        when (filter) {
            Filter.ALL -> {
                val all = songs + videos
                // The best few songs, then artists and albums before the long tail.
                songSection("Songs", songs.take(TOP_SONGS), all, onPlay)
                if (results.artists.isNotEmpty()) item(key = "artists") {
                    SectionHeader("Artists")
                    TileRow {
                        items(results.artists, key = { it.id }) { a ->
                            Tile(a.name, null, a.thumbnailUrl, CircleShape, Symbols.Person) { onOpenArtist(a) }
                        }
                    }
                }
                if (results.albums.isNotEmpty()) item(key = "albums") {
                    SectionHeader("Albums")
                    TileRow {
                        items(results.albums, key = { it.id }) { a ->
                            Tile(a.title, a.artistName, a.thumbnailUrl, MaterialTheme.shapes.large, Symbols.LibraryMusic) { onOpenAlbum(a) }
                        }
                    }
                }
                songSection("More songs", songs.drop(TOP_SONGS), all, onPlay)
                songSection("Videos", videos, all, onPlay)
            }
            // Original audio only, never YouTube videos.
            Filter.SONGS -> {
                songSection("Songs", songs, songs, onPlay)
                if (songs.isEmpty()) nothing("No songs found")
            }
            Filter.ALBUMS -> {
                items(results.albums, key = { it.id }) { a ->
                    ResultRow(
                        a.title,
                        listOfNotNull(a.artistName.ifBlank { null }, a.year?.toString()).joinToString(" · "),
                        a.thumbnailUrl, MaterialTheme.shapes.medium, Symbols.LibraryMusic,
                    ) { onOpenAlbum(a) }
                }
                if (results.albums.isEmpty()) nothing("No albums found")
            }
            Filter.ARTISTS -> {
                items(results.artists, key = { it.id }) { a ->
                    ResultRow(a.name, "Artist", a.thumbnailUrl, CircleShape, Symbols.Person) { onOpenArtist(a) }
                }
                if (results.artists.isEmpty()) nothing("No artists found")
            }
        }
    }
}

private const val TOP_SONGS = 5

private fun LazyListScope.nothing(title: String) = item(key = "nothing") {
    EmptyState(
        title = title,
        subtitle = "Try the All filter for more results.",
        modifier = Modifier.fillParentMaxHeight(0.6f),
    )
}

private fun LazyListScope.songSection(
    title: String,
    tracks: List<Track>,
    queue: List<Track>,
    onPlay: (Track, List<Track>) -> Unit,
) {
    if (tracks.isEmpty()) return
    item(key = "hdr_$title") { SectionHeader(title) }
    items(tracks, key = { "${title}_${it.id}" }) { track ->
        TrackRow(track = track, onClick = { onPlay(track, queue) })
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun TileRow(content: LazyListScope.() -> Unit) = LazyRow(
    contentPadding = PaddingValues(horizontal = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    content = content,
)

@Composable
private fun Tile(title: String, subtitle: String?, image: String?, shape: Shape, placeholder: Symbol, onClick: () -> Unit) {
    Column(
        Modifier
            .width(120.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Art(image, shape, placeholder, Modifier.size(112.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ResultRow(title: String, subtitle: String, image: String?, shape: Shape, placeholder: Symbol, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Art(image, shape, placeholder, Modifier.size(56.dp)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun Art(image: String?, shape: Shape, placeholder: Symbol, modifier: Modifier) {
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            AsyncImage(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(placeholder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
