package com.tunedplus.music.ui.screens.player

import com.tunedplus.music.ui.components.playerColorScheme
import com.tunedplus.music.ui.components.rememberCoverColor
import androidx.compose.animation.animateColorAsState
import com.tunedplus.music.ui.components.rememberArtworkUrl
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.StrokeCap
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
import androidx.compose.runtime.LaunchedEffect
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
    streamDetails: () -> com.tunedplus.music.playback.StreamDetails? = { null },
    onAddToPlaylist: () -> Unit = {},
) {
    // The player wears the cover's colors (always a dark scheme), like YouTube Music.
    val coverColor = rememberCoverColor(rememberArtworkUrl(track))
    val tinted = remember(coverColor) { coverColor?.let(::playerColorScheme) }
    val base = MaterialTheme.colorScheme
    val scheme = tinted ?: base
    // Ease between songs' colors instead of jumping.
    val animated = scheme.copy(
        surface = animateColorAsState(scheme.surface, tween(600), label = "bg").value,
        primary = animateColorAsState(scheme.primary, tween(600), label = "primary").value,
        secondaryContainer = animateColorAsState(scheme.secondaryContainer, tween(600), label = "tonal").value,
    )
    MaterialTheme(colorScheme = animated, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides animated.onSurface,
        ) {
            NowPlayingBody(
                track = track,
                isPlaying = isPlaying,
                isLiked = isLiked,
                isDownloaded = isDownloaded,
                isDownloading = isDownloading,
                hasNext = hasNext,
                hasPrevious = hasPrevious,
                positionFlow = positionFlow,
                repeatMode = repeatMode,
                sleepActive = sleepActive,
                queue = queue,
                currentIndex = currentIndex,
                loadingMore = loadingMore,
                onJumpTo = onJumpTo,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onToggleLike = onToggleLike,
                onToggleDownload = onToggleDownload,
                onCycleRepeat = onCycleRepeat,
                onSetSleepTimer = onSetSleepTimer,
                onSeek = onSeek,
                onOpenArtist = onOpenArtist,
                onCollapse = onCollapse,
                streamDetails = streamDetails,
                onAddToPlaylist = onAddToPlaylist,
            )
        }
    }
}

@Composable
private fun NowPlayingBody(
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
    streamDetails: () -> com.tunedplus.music.playback.StreamDetails? = { null },
    onAddToPlaylist: () -> Unit = {},
) {
    var showLyrics by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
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
            model = rememberArtworkUrl(track),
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
                IconButton(onClick = { showInfo = true }) {
                    Icon(Symbols.Info, contentDescription = "Stream info", size = 22.dp)
                }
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
                        model = rememberArtworkUrl(track),
                        contentDescription = "Album art. Tap for lyrics",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth(0.84f)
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

            // Seek bar: a flat M3 track with a slim bar thumb.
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
                        thumbSize = DpSize(4.dp, 24.dp),
                    )
                },
                track = { st -> SliderDefaults.Track(sliderState = st, drawStopIndicator = null, thumbTrackGapSize = 4.dp) },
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
                Modifier.fillMaxWidth(0.86f).height(64.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onPrevious,
                    enabled = hasPrevious,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Icon(Symbols.SkipPrevious, contentDescription = "Previous", size = 28.dp, filled = true)
                }
                val corner by animateDpAsState(if (isPlaying) 20.dp else 32.dp, label = "playShape")
                FilledIconButton(
                    onClick = onPlayPause,
                    shape = RoundedCornerShape(corner),
                    modifier = Modifier.weight(1.5f).fillMaxHeight(),
                ) {
                    Icon(
                        if (isPlaying) Symbols.Pause else Symbols.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        size = 34.dp,
                        filled = true,
                    )
                }
                FilledTonalIconButton(
                    onClick = onNext,
                    enabled = hasNext,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    Icon(Symbols.SkipNext, contentDescription = "Next", size = 28.dp, filled = true)
                }
            }

            // Secondary actions, evenly spaced toggles.
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(
                    checked = showLyrics,
                    onCheckedChange = { showLyrics = it },
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = scheme.primary),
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
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Symbols.PlaylistAdd, contentDescription = "Add to playlist")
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

    if (showInfo) {
        StreamInfoSheet(details = streamDetails, onDismiss = { showInfo = false })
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
                            model = rememberArtworkUrl(t),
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

/** Technical details of what's playing: codec, bitrate, sample rate, bit depth, loudness… */
@Composable
private fun StreamInfoSheet(
    details: () -> com.tunedplus.music.playback.StreamDetails?,
    onDismiss: () -> Unit,
) {
    // Re-read every second: the format and loudness fill in as the song plays.
    var d by remember { mutableStateOf(details()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            d = details()
        }
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 32.dp)) {
            Text(
                "Stream info",
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(4.dp))
            val info = d
            if (info == null) {
                Text("Nothing is playing.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp))
                return@Column
            }
            Text(
                "${info.track.title} · ${info.track.artistName}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(8.dp))
            val f = info.format
            val mime = f?.mimeType ?: info.stream?.mimeType
            val bitrate = info.stream?.bitrateKbps ?: f?.bitrateKbps
            val rows = buildList {
                add("Source" to info.track.source.displayName)
                add("Quality" to (info.stream?.quality ?: info.track.maxQuality).chipLabel)
                add("Codec" to (codecName(mime, f?.codecs) ?: "Unknown"))
                add("Bitrate" to (bitrate?.let { "$it kbps" } ?: if (codecName(mime, null)?.startsWith("FLAC") == true) "Variable (lossless)" else "Unknown"))
                add("Sample rate" to (f?.sampleRateHz?.let { hz -> if (hz % 1000 == 0) "${hz / 1000} kHz" else "%.1f kHz".format(hz / 1000f) } ?: "Unknown"))
                f?.bitDepth?.let { add("Bit depth" to "$it-bit") }
                add("Channels" to when (f?.channels) { null -> "Unknown"; 1 -> "Mono"; 2 -> "Stereo"; else -> "${f.channels} channels" })
                add("Loudness" to (info.loudnessLufs?.let { "%.1f LUFS".format(it) + if (info.normalization) " → −14 LUFS" else "" } ?: if (info.normalization) "Measuring…" else "Normalization off"))
                add("Headphone EQ" to (info.eqProfile ?: "Off"))
                f?.decoderName?.let { add("Decoder" to it) }
            }
            com.tunedplus.music.ui.components.SettingsGroup {
                rows.forEach { (label, value) ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(
                                value,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun codecName(mime: String?, codecs: String?): String? {
    val m = mime?.lowercase() ?: return codecs
    return when {
        "opus" in m -> "Opus"
        "flac" in m -> "FLAC"
        "mp4a" in m || "aac" in m || m == "audio/mp4" -> if (codecs?.contains("mp4a.40.5") == true) "HE-AAC" else "AAC"
        "mpeg" in m || "mp3" in m -> "MP3"
        "vorbis" in m -> "Vorbis"
        "alac" in m -> "ALAC"
        "eac3" in m || "e-ac-3" in m -> "Dolby Digital Plus"
        "ac3" in m -> "Dolby Digital"
        "wav" in m || "raw" in m -> "PCM"
        else -> m.substringAfter('/').uppercase()
    }
}
