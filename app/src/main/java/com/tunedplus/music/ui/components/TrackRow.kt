package com.tunedplus.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track

/** A Material 3 two-line list item: artwork, title, artist, and a fidelity badge. */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val longPress = com.tunedplus.music.ui.screens.playlist.LocalTrackLongPress.current
    ListItem(
        // Rounded, inset rows like Pixel lists: the ripple and the "now playing" highlight are pills.
        modifier = modifier
            .padding(horizontal = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClick = onClick,
                onLongClick = longPress?.let { handler -> { handler(track) } },
                onLongClickLabel = "Add to playlist",
            ),
        colors = ListItemDefaults.colors(
            containerColor = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        ),
        leadingContent = {
            AsyncImage(
                model = rememberArtworkUrl(track),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        },
        headlineContent = {
            Text(
                track.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (highlighted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(track.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = trailing ?: { QualityChip(track.maxQuality) },
    )
}
