package com.tunedplus.music.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * Compact player docked above the navigation bar; tap to expand into Now Playing.
 * Pixel-style: a fully rounded container, a play button that morphs from circle (paused) to
 * squircle (playing), and a slim rounded progress line.
 */
@Composable
fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    positionFlow: StateFlow<Long>,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    hasNext: Boolean,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = "Open player", onClick = onExpand)
                    .padding(start = 10.dp, top = 10.dp, bottom = 4.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = rememberArtworkUrl(track),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.artistName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val corner by animateDpAsState(if (isPlaying) 14.dp else 24.dp, label = "playShape")
                FilledIconButton(
                    onClick = onPlayPause,
                    shape = RoundedCornerShape(corner),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        if (isPlaying) Symbols.Pause else Symbols.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        filled = true,
                    )
                }
                IconButton(onClick = onNext, enabled = hasNext) {
                    Icon(Symbols.SkipNext, contentDescription = "Next", filled = true)
                }
            }
            // Collected here so only this bar recomposes with playback progress.
            val positionMs by positionFlow.collectAsStateWithLifecycle()
            val duration = track.durationMs
            LinearProgressIndicator(
                progress = {
                    if (duration > 0) (positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 12.dp)
                    .height(4.dp),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}
