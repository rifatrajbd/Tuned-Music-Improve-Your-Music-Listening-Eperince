package com.tunedplus.music.ui.screens.offline

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.ui.components.EmptyState
import com.tunedplus.music.ui.components.TrackRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineScreen(
    onPlay: (Track, List<Track>) -> Unit,
    isOnline: Boolean,
    viewModel: OfflineViewModel = hiltViewModel(),
) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val local by viewModel.localTracks.collectAsStateWithLifecycle()
    // Auto-cached songs are a safety net, not a library: list them only when there's no
    // connection, so the tab normally shows just your downloads and device music.
    val cached by viewModel.readyOffline.collectAsStateWithLifecycle()
    val ready = if (isOnline) emptyList() else cached

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
    TopAppBar(
        title = { Text("Offline", style = MaterialTheme.typography.headlineMediumEmphasized) },
        windowInsets = WindowInsets(0, 0, 0, 0),
        scrollBehavior = scrollBehavior,
    )
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
    ) {
        item {
            if (!isOnline && (downloads.isNotEmpty() || local.isNotEmpty() || ready.isNotEmpty())) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Text(
                        "No connection: showing music that plays offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
        if (downloads.isEmpty() && local.isEmpty() && ready.isEmpty()) {
            item {
                EmptyState(
                    title = if (isOnline) "No offline music yet" else "You're offline",
                    subtitle = if (isOnline) "Download songs from the player, or sync music on this device." else "Downloaded songs and music on this device will show here.",
                    icon = Symbols.CloudOff,
                    modifier = Modifier.fillParentMaxHeight(0.6f),
                )
            }
        }
        if (downloads.isNotEmpty()) {
            item { Header("Downloaded") }
            items(downloads, key = { "dl_" + it.id }) { TrackRow(track = it, onClick = { onPlay(it, downloads) }) }
        }
        if (ready.isNotEmpty()) {
            item { Header("Also playable offline") }
            items(ready, key = { "ready_" + it.id }) { TrackRow(track = it, onClick = { onPlay(it, ready) }) }
        }
        if (local.isNotEmpty()) {
            item { Header("On this device") }
            items(local, key = { "loc_" + it.id }) { TrackRow(track = it, onClick = { onPlay(it, local) }) }
        }
    }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp))
}
