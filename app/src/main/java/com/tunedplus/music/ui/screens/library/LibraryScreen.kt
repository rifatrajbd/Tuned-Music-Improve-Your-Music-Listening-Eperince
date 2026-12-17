package com.tunedplus.music.ui.screens.library

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.material3.ButtonDefaults
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.Alignment
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.TrackRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onPlay: (Track, List<Track>) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenPlaylist: (Long) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var newPlaylist by remember { mutableStateOf(false) }
    val liked by viewModel.likedSongs.collectAsStateWithLifecycle()
    val local by viewModel.localTracks.collectAsStateWithLifecycle()
    val localEnabled by viewModel.localSyncEnabled.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val matching by viewModel.matching.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permission = if (Build.VERSION.SDK_INT >= 33)
        android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) viewModel.syncLocal() }

    fun requestSync() {
        val has = ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (has) viewModel.syncLocal() else permissionLauncher.launch(permission)
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
    TopAppBar(
        title = { Text("Library", style = MaterialTheme.typography.headlineMediumEmphasized) },
        windowInsets = WindowInsets(0, 0, 0, 0),
        scrollBehavior = scrollBehavior,
    )
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
    ) {
        // Pixel-style shortcut tiles.
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ShortcutTile(Symbols.History, "History", onOpenHistory, Modifier.weight(1f))
                ShortcutTile(Symbols.BarChart, "Stats", onOpenStats, Modifier.weight(1f))
                if (localEnabled) {
                    ShortcutTile(
                        Symbols.Sync,
                        if (syncing) "Scanning…" else "Sync",
                        { requestSync() },
                        Modifier.weight(1f),
                        enabled = !syncing,
                    )
                    if (local.isNotEmpty()) {
                        ShortcutTile(
                            Symbols.AutoFixHigh,
                            if (matching) "Matching…" else "Match tags",
                            viewModel::matchMetadata,
                            Modifier.weight(1f),
                            enabled = !matching,
                        )
                    }
                }
            }
        }

        item {
            SectionHeader("Playlists", if (playlists.isEmpty()) "Make your own mixes" else "${playlists.size}") {
                FilledTonalIconButton(onClick = { newPlaylist = true }) {
                    Icon(Symbols.Add, contentDescription = "New playlist")
                }
            }
        }
        items(playlists, key = { "pl_" + it.id }) { p ->
            androidx.compose.material3.ListItem(
                headlineContent = { Text(p.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                supportingContent = { Text("${p.songCount} ${if (p.songCount == 1) "song" else "songs"}") },
                leadingContent = {
                    com.tunedplus.music.ui.screens.playlist.PlaylistCover(null, Modifier.size(52.dp), url = p.cover)
                },
                colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable { onOpenPlaylist(p.id) },
            )
        }

        if (liked.isEmpty() && local.isEmpty()) {
            item {
                EmptyState(
                    title = "Your library is empty",
                    subtitle = if (localEnabled) "Like songs or sync your device music and they'll show up here."
                    else "Like songs and they'll show up here.",
                    modifier = Modifier.fillParentMaxHeight(0.6f),
                )
            }
        }

        if (liked.isNotEmpty()) {
            item {
                SectionHeader("Liked songs", "${liked.size} songs") {
                    FilledTonalIconButton(onClick = { liked.shuffled().let { q -> onPlay(q.first(), q) } }) {
                        Icon(Symbols.Shuffle, contentDescription = "Shuffle liked songs")
                    }
                    FilledIconButton(onClick = { onPlay(liked.first(), liked) }) {
                        Icon(Symbols.PlayArrow, contentDescription = "Play liked songs")
                    }
                }
            }
            items(liked, key = { "liked_" + it.id }) { track ->
                TrackRow(track = track, onClick = { onPlay(track, liked) })
            }
        }

        if (local.isNotEmpty()) {
            item { SectionHeader("On this device", "${local.size} songs") }
            items(local, key = { "local_" + it.id }) { track ->
                TrackRow(track = track, onClick = { onPlay(track, local) })
            }
        }
    }
    }
    if (newPlaylist) {
        NewPlaylistDialog(
            onCreate = { name -> newPlaylist = false; viewModel.createPlaylist(name, onOpenPlaylist) },
            onDismiss = { newPlaylist = false },
        )
    }
}

@Composable
private fun NewPlaylistDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) =
    com.tunedplus.music.ui.screens.playlist.NameDialog("New playlist", "", "Create", onCreate, onDismiss)

@Composable
private fun SectionHeader(
    text: String,
    supporting: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.titleLargeEmphasized)
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        actions()
    }
}

@Composable
private fun ShortcutTile(
    icon: com.tunedplus.music.ui.components.Symbol,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    androidx.compose.material3.Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier.height(84.dp),
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(icon, contentDescription = null, filled = true)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
