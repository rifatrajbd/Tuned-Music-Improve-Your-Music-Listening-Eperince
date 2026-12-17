package com.tunedplus.music.ui.screens.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import com.tunedplus.music.ui.components.TrackRow
import com.tunedplus.music.ui.components.rememberArtworkUrl

@Composable
fun PlaylistScreen(
    onBack: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit,
    vm: PlaylistDetailViewModel = hiltViewModel(),
) {
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val name = playlist?.name.orEmpty()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Symbols.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Symbols.MoreVert, contentDescription = "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Symbols.Edit, contentDescription = null) },
                                onClick = { menu = false; renaming = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete playlist") },
                                leadingIcon = { Icon(Symbols.Delete, contentDescription = null) },
                                onClick = { menu = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlaylistCover(tracks.firstOrNull(), Modifier.size(200.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        modifier = Modifier.padding(top = 16.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (tracks.isNotEmpty()) {
                        Row(
                            Modifier.padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(onClick = { onPlay(tracks.first(), tracks) }) {
                                Icon(Symbols.PlayArrow, contentDescription = null, size = ButtonDefaults.IconSize, filled = true)
                                Text("Play", Modifier.padding(start = ButtonDefaults.IconSpacing))
                            }
                            FilledTonalButton(onClick = { tracks.shuffled().let { onPlay(it.first(), it) } }) {
                                Icon(Symbols.Shuffle, contentDescription = null, size = ButtonDefaults.IconSize)
                                Text("Shuffle", Modifier.padding(start = ButtonDefaults.IconSpacing))
                            }
                        }
                    }
                }
            }
            if (tracks.isEmpty()) {
                item {
                    EmptyState(
                        title = "No songs yet",
                        subtitle = "Long-press any song, or use the playlist button in the player, to add it here.",
                        icon = Symbols.PlaylistAdd,
                        modifier = Modifier.fillParentMaxHeight(0.5f),
                    )
                }
            }
            items(tracks, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    onClick = { onPlay(track, tracks) },
                    trailing = {
                        IconButton(onClick = { vm.remove(track) }) {
                            Icon(Symbols.Close, contentDescription = "Remove from playlist")
                        }
                    },
                )
            }
        }
    }

    if (renaming) {
        NameDialog(
            title = "Rename playlist",
            initial = name,
            confirm = "Rename",
            onConfirm = { vm.rename(it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Symbols.Delete, contentDescription = null) },
            title = { Text("Delete \"$name\"?") },
            text = { Text("The playlist is removed. The songs stay in your library.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(); onBack() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** The first song's cover, or a playlist icon on a tonal tile. */
@Composable
fun PlaylistCover(first: Track?, modifier: Modifier = Modifier, url: String? = null) {
    val art = url ?: rememberArtworkUrl(first)
    Box(
        modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            AsyncImage(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                Symbols.QueueMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                size = 40.dp,
            )
        }
    }
}

/** Text-field dialog for naming a playlist. */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Name") },
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
