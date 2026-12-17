package com.tunedplus.music.ui.screens.player

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.DpSize
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.material3.ButtonDefaults
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.ui.components.QualityChip

@Composable
fun NowPlayingScreen(
    track: Track,
    isPlaying: Boolean,
    isLiked: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    hasNext: Boolean,
    hasPrevious: Boolean,
    positionFlow: kotlinx.coroutines.flow.StateFlow<Long>,
    repeatMode: Int,
    sleepActive: Boolean,
    queue: List<Track>,
    currentIndex: Int,
    loadingMore: Boolean = false,
    onJumpTo: (Int) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDownload: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onSeek: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onCollapse: () -> Unit,
    wavySeekBar: Boolean = true,
) {
    var showLyrics by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    // Collected here (not at the app root) so only this screen recomposes with playback progress.
    val positionMs by positionFlow.collectAsStateWithLifecycle()

    // This overlay isn't inside a Surface, so provide the content color explicitly.
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
    Box(
        Modifier
            .fillMaxSize()
            // Opaque base so the screen behind never shows through, and swallow touches so they
            // don't reach the screen underneath.
            .background(scheme.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        AsyncImage(
            model = track.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(64.dp),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        // blur() does nothing before Android 12, so use a heavier scrim there.
                        scheme.surface.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) 0.45f else 0.8f),
                        scheme.surface.copy(alpha = 0.96f),
                    )
                )
            )
        )

        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar: collapse · context · queue
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) {
                    Icon(Symbols.KeyboardArrowDown, contentDescription = "Minimize player")
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        track.albumTitle?.takeIf { it.isNotBlank() } ?: track.artistName,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                // Balances the minimize button so the title stays centred (queue is in the row below).
                Spacer(Modifier.size(48.dp))
            }

            // Artwork ⇄ lyrics. Tapping the cover (or the Lyrics button) flips it over; the
            // lyrics side has no card behind it and uses the whole area, not just the square.
            val rotation by animateFloatAsState(if (showLyrics) 180f else 0f, tween(550), label = "flip")
            val density = LocalDensity.current
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (rotation <= 90f) {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = "Album art. Tap for lyrics",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .graphicsLayer {
                                rotationY = rotation
                                cameraDistance = 14f * density.density
                            }
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(scheme.surfaceContainerHighest)
                            .clickable(role = Role.Button, onClickLabel = "Show lyrics") { showLyrics = true },
                    )
                } else {
                    LyricsPanel(
                        track = track,
                        positionMs = positionMs,
                        onSeek = onSeek,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationY = rotation - 180f
                                cameraDistance = 14f * density.density
                            },
                    )
                }
            }

            // Title · artist on the left, like on the right — Pixel's media layout.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.basicMarquee(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            track.artistName,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button) { onCollapse(); onOpenArtist(track.artistName) }
                                .padding(vertical = 2.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        QualityChip(track.maxQuality)
                    }
                }
                FilledTonalIconToggleButton(
                    checked = isLiked,
                    onCheckedChange = { onToggleLike() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        Symbols.Favorite,
                        contentDescription = if (isLiked) "Remove from liked songs" else "Add to liked songs",
                        filled = isLiked,
                    )
                }
            }

            // Seek bar: a wavy track that waves while the music plays (or the flat M3 track).
            Spacer(Modifier.height(12.dp))
            val duration = track.durationMs.coerceAtLeast(1L)
            // While dragging, the thumb follows the finger and we seek once on release.
            var dragFraction by remember(track.id) { mutableStateOf<Float?>(null) }
            val fraction = dragFraction ?: (positionMs.coerceIn(0, duration).toFloat() / duration)
            val seekInteraction = remember { MutableInteractionSource() }
            Slider(
                value = fraction,
                onValueChange = { dragFraction = it },
                onValueChangeFinished = {
                    dragFraction?.let { onSeek((it * duration).toLong()) }
                    dragFraction = null
                },
                interactionSource = seekInteraction,
                thumb = {
                    SliderDefaults.Thumb(
                        interactionSource = seekInteraction,
                        thumbSize = DpSize(4.dp, 28.dp),
                    )
                },
                track = { st ->
                    if (wavySeekBar) {
                        LinearWavyProgressIndicator(
                            progress = { st.value },
                            amplitude = { if (isPlaying && dragFraction == null) 1f else 0f },
                            wavelength = 36.dp,
                            stroke = Stroke(width = with(density) { 6.dp.toPx() }, cap = StrokeCap.Round),
                            trackStroke = Stroke(width = with(density) { 6.dp.toPx() }, cap = StrokeCap.Round),
                            modifier = Modifier.fillMaxWidth().height(16.dp),
                        )
                    } else {
                        SliderDefaults.Track(sliderState = st, drawStopIndicator = null)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            val shownPosition = dragFraction?.let { (it * duration).toLong() } ?: positionMs
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(shownPosition), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text(fmt(track.durationMs), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }

            // Transport: M3 Expressive connected buttons — a wide play pill between two tonal
            // skip buttons. Press squishes the shape; play morphs pill ⇄ rounded square.
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().height(88.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onPrevious,
                    enabled = hasPrevious,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Icon(Symbols.SkipPrevious, contentDescription = "Previous", size = 36.dp, filled = true)
                }
                val corner by animateDpAsState(if (isPlaying) 28.dp else 44.dp, label = "playShape")
                FilledIconButton(
                    onClick = onPlayPause,
                    shape = RoundedCornerShape(corner),
                    modifier = Modifier.weight(1.6f).fillMaxHeight(),
                ) {
                    Icon(
                        if (isPlaying) Symbols.Pause else Symbols.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        size = 44.dp,
                        filled = true,
                    )
                }
                FilledTonalIconButton(
                    onClick = onNext,
                    enabled = hasNext,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Icon(Symbols.SkipNext, contentDescription = "Next", size = 36.dp, filled = true)
                }
            }

            // Secondary actions, evenly spaced toggles.
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconToggleButton(
                    checked = showLyrics,
                    onCheckedChange = { showLyrics = it },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(Symbols.Lyrics, contentDescription = if (showLyrics) "Hide lyrics" else "Show lyrics", filled = showLyrics)
                }
                IconToggleButton(
                    checked = repeatMode != 0,
                    onCheckedChange = { onCycleRepeat() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(
                        if (repeatMode == 2) Symbols.RepeatOne else Symbols.Repeat,
                        contentDescription = when (repeatMode) { 1 -> "Repeat all"; 2 -> "Repeat one"; else -> "Repeat off" },
                    )
                }
                IconToggleButton(
                    checked = sleepActive,
                    onCheckedChange = { showSleepDialog = true },
                    shapes = IconButtonDefaults.toggleableShapes(),
                ) {
                    Icon(Symbols.Bedtime, contentDescription = if (sleepActive) "Sleep timer on" else "Sleep timer", filled = sleepActive)
                }
                IconButton(onClick = onToggleDownload, enabled = !isDownloading && !isDownloaded) {
                    when {
                        isDownloading -> LoadingIndicator(Modifier.size(28.dp))
                        isDownloaded -> Icon(Symbols.CheckCircle, contentDescription = "Downloaded", tint = scheme.primary, filled = true)
                        else -> Icon(Symbols.Download, contentDescription = "Download")
                    }
                }
                IconButton(
                    onClick = { showQueue = true },
                    modifier = Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount -> if (dragAmount < -8f) showQueue = true }
                    },
                ) {
                    Icon(Symbols.QueueMusic, contentDescription = "Up next")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    }

    if (showQueue) {
        QueueSheet(
            queue = queue,
            currentIndex = currentIndex,
            loadingMore = loadingMore,
            onJumpTo = { onJumpTo(it); showQueue = false },
            onDismiss = { showQueue = false },
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            active = sleepActive,
            onPick = { onSetSleepTimer(it); showSleepDialog = false },
            onDismiss = { showSleepDialog = false },
        )
    }
}

@Composable
private fun SleepTimerDialog(active: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var choice by remember { mutableStateOf(30) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Symbols.Bedtime, contentDescription = null) },
        title = { Text("Sleep timer") },
        text = {
            Column {
                val options = listOf(15, 30, 45, 60).map { it to "$it minutes" } +
                    (com.tunedplus.music.playback.PlayerConnection.SLEEP_END_OF_SONG to "End of this song")
                options.forEach { (m, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(role = Role.RadioButton) { choice = m },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == m, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Text(
                    "Music fades out gently before it stops.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPick(choice) }) { Text("Start") } },
        dismissButton = {
            if (active) TextButton(onClick = { onPick(0) }) { Text("Turn off") }
            else TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun fmt(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    loadingMore: Boolean,
    onJumpTo: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Up next",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth(), state = listState) {
            itemsIndexed(queue, key = { i, t -> "$i-${t.id}" }) { i, t ->
                val current = i == currentIndex
                ListItem(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .clip(MaterialTheme.shapes.large)
                        .clickable { onJumpTo(i) },
                    colors = ListItemDefaults.colors(
                        containerColor = if (current) MaterialTheme.colorScheme.secondaryContainer
                        else androidx.compose.ui.graphics.Color.Transparent,
                    ),
                    leadingContent = {
                        AsyncImage(
                            model = t.thumbnailUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
                        )
                    },
                    headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(t.artistName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = if (current) {
                        { Icon(Symbols.Equalizer, contentDescription = "Now playing", tint = MaterialTheme.colorScheme.primary, filled = true) }
                    } else null,
                )
            }
            if (loadingMore) {
                item(key = "loading_more") {
                    Row(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoadingIndicator(Modifier.size(18.dp))
                        Text(
                            "Finding more songs like this…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        }
    }
}
