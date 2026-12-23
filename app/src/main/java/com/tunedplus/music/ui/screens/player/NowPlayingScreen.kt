package com.tunedplus.music.ui.screens.player

import com.tunedplus.music.ui.components.playerColorScheme
import com.tunedplus.music.ui.components.rememberCoverColor
import androidx.compose.animation.animateColorAsState
import com.tunedplus.music.ui.components.rememberArtworkUrl
import androidx.compose.foundation.layout.fillMaxHeight
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track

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
    clock: com.tunedplus.music.playback.SongClock,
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
    if (tinted != null) LightStatusBarIcons()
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
                clock = clock,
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
    clock: com.tunedplus.music.playback.SongClock,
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
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme

    val coverPane: @Composable (Modifier, Boolean) -> Unit = { modifier, wide ->
        Box(modifier) {
            Crossfade(showLyrics, animationSpec = tween(400), label = "lyrics") { lyrics ->
                if (lyrics) {
                    LyricsPanel(
                        track, clock, onSeek,
                        Modifier.fillMaxSize().topBarInsets().padding(top = 64.dp, start = 24.dp, end = 24.dp),
                    )
                } else {
                    FullCover(rememberArtworkUrl(track), fadeToEnd = wide, onClick = { showLyrics = true })
                }
            }
            PlayerTopBar(
                title = track.albumTitle?.takeIf { it.isNotBlank() } ?: track.artistName,
                onCollapse = onCollapse,
                onInfo = { showInfo = true },
            )
        }
    }
    val controls: @Composable () -> Unit = {
        TitleRow(track, isLiked, onToggleLike, onOpenArtist = { onCollapse(); onOpenArtist(track.artistName) })
        Spacer(Modifier.height(10.dp))
        SeekSection(track, positionFlow, onSeek)
        Spacer(Modifier.height(14.dp))
        TransportButtons(isPlaying, hasPrevious, hasNext, onPrevious, onPlayPause, onNext)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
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
        Spacer(Modifier.height(10.dp))
        PlayingNextBar(
            // Repeat all wraps around to the first song.
            next = queue.getOrNull(currentIndex + 1) ?: queue.firstOrNull().takeIf { repeatMode == 1 },
            loadingMore = loadingMore,
            onClick = { showQueue = true },
        )
    }

    // This overlay isn't inside a Surface, so provide the content color explicitly.
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                // Opaque base so the screen behind never shows through, and swallow touches so they
                // don't reach the screen underneath.
                .background(scheme.surface)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            val wide = maxWidth > maxHeight
            PlayerBackdrop(rememberArtworkUrl(track))
            if (wide) {
                // Landscape: cover on one side, controls on the other.
                Row(Modifier.fillMaxSize()) {
                    coverPane(Modifier.weight(1f).fillMaxHeight(), true)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                    ) { controls() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    coverPane(Modifier.weight(1f).fillMaxWidth(), false)
                    Column(Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp)) {
                        controls()
                    }
                }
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
