package com.tunedplus.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.core.model.Track

/** Everything you can do with a song, opened by long-pressing it anywhere in the app. */
@Composable
fun TrackMenuSheet(
    track: Track,
    isLiked: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
    onDismiss: () -> Unit,
) {
    @Composable
    fun action(icon: Symbol, label: String, filled: Boolean = false, onClick: () -> Unit) {
        ListItem(
            headlineContent = { Text(label) },
            leadingContent = { Icon(icon, contentDescription = null, filled = filled) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier
                .clickable(role = Role.Button) { onDismiss(); onClick() }
                .padding(horizontal = 8.dp),
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            ListItem(
                headlineContent = {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = { Text(track.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingContent = {
                    AsyncImage(
                        model = rememberArtworkUrl(track),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(56.dp).clip(MaterialTheme.shapes.medium),
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            action(Symbols.PlaylistPlay, "Play next", onClick = onPlayNext)
            action(Symbols.QueueMusic, "Add to queue", onClick = onAddToQueue)
            action(Symbols.Favorite, if (isLiked) "Remove from liked songs" else "Like", filled = isLiked, onClick = onToggleLike)
            // Songs from the phone's own storage have nothing to download.
            if (track.source != SourceType.LOCAL) {
                when {
                    isDownloading -> ListItem(
                        headlineContent = { Text("Downloading…") },
                        leadingContent = { Icon(Symbols.Download, contentDescription = null) },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            headlineColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    isDownloaded -> action(Symbols.Delete, "Remove download", onClick = onToggleDownload)
                    else -> action(Symbols.Download, "Download", onClick = onToggleDownload)
                }
            }
            action(Symbols.PlaylistAdd, "Add to playlist", onClick = onAddToPlaylist)
            if (track.artistName.isNotBlank()) action(Symbols.Person, "Go to artist", onClick = onOpenArtist)
            if (!track.albumTitle.isNullOrBlank()) action(Symbols.LibraryMusic, "Go to album", onClick = onOpenAlbum)
        }
    }
}
