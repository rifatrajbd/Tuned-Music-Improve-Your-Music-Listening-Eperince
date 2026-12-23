package com.tunedplus.music.ui.screens.player

import android.app.Activity
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.QualityChip
import com.tunedplus.music.ui.components.Symbols
import com.tunedplus.music.ui.components.rememberArtworkUrl
import kotlinx.coroutines.flow.StateFlow

/** Status bar and any side cutout: for content at the top of the cover pane. */
@Composable
internal fun Modifier.topBarInsets(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))

/** The player is dark whatever the app theme: keep the clock and battery readable while it's open. */
@Composable
internal fun LightStatusBarIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

/** The cover's color behind everything, with a soft blur of the cover itself on Android 12+. */
@Composable
internal fun PlayerBackdrop(url: String?) {
    val scheme = MaterialTheme.colorScheme
    val canBlur = Build.VERSION.SDK_INT >= 31
    if (canBlur) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(64.dp),
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to if (canBlur) scheme.surface.copy(alpha = 0.5f) else scheme.surfaceContainerHighest,
                0.6f to if (canBlur) scheme.surface.copy(alpha = 0.92f) else scheme.surface,
                1f to if (canBlur) scheme.surface.copy(alpha = 0.97f) else scheme.surface,
            )
        )
    )
}

/**
 * The cover, edge to edge and behind the status bar, dissolving into the backdrop at the bottom
 * (or, with [fadeToEnd], towards the controls beside it in landscape).
 */
@Composable
internal fun FullCover(url: String?, fadeToEnd: Boolean, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Covers are square: on tall screens stop a little past that instead of cropping the sides away.
        val coverHeight = if (fadeToEnd) maxHeight else minOf(maxHeight, maxWidth * 1.15f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(coverHeight)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val mask = if (fadeToEnd) {
                        val rtl = layoutDirection == LayoutDirection.Rtl
                        Brush.horizontalGradient(
                            0.7f to Color.Black, 1f to Color.Transparent,
                            startX = if (rtl) size.width else 0f,
                            endX = if (rtl) 0f else size.width,
                        )
                    } else {
                        Brush.verticalGradient(0.6f to Color.Black, 1f to Color.Transparent)
                    }
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "Show lyrics",
                    onClick = onClick,
                ),
        ) {
            Crossfade(url, animationSpec = tween(400), label = "cover") { image ->
                if (image == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Symbols.MusicNote, contentDescription = null, size = 96.dp)
                    }
                } else {
                    AsyncImage(
                        model = image,
                        contentDescription = "Album art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/** Floats over the cover, so every item has its own backing to stay readable on any artwork. */
@Composable
internal fun PlayerTopBar(title: String, onCollapse: () -> Unit, onInfo: () -> Unit) {
    val backing = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
    val colors = IconButtonDefaults.filledIconButtonColors(
        containerColor = backing,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
    Row(
        Modifier.fillMaxWidth().topBarInsets().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledIconButton(onClick = onCollapse, colors = colors, modifier = Modifier.size(48.dp)) {
            Icon(Symbols.KeyboardArrowDown, contentDescription = "Minimize player")
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Surface(shape = CircleShape, color = backing, contentColor = MaterialTheme.colorScheme.onSurface) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        FilledIconButton(onClick = onInfo, colors = colors, modifier = Modifier.size(48.dp)) {
            Icon(Symbols.Info, contentDescription = "Stream info", size = 22.dp)
        }
    }
}

@Composable
internal fun TitleRow(track: Track, isLiked: Boolean, onToggleLike: () -> Unit, onOpenArtist: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.headlineMediumEmphasized,
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    track.artistName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClick = onOpenArtist)
                        .padding(vertical = 2.dp),
                )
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
}

/** A flat M3 track with a slim bar thumb, and the times below it. */
@Composable
internal fun SeekSection(track: Track, positionFlow: StateFlow<Long>, onSeek: (Long) -> Unit) {
    // Collected here so only this section recomposes with playback progress.
    val positionMs by positionFlow.collectAsStateWithLifecycle()
    val duration = track.durationMs.coerceAtLeast(1L)
    // While dragging, the thumb follows the finger and we seek once on release.
    var dragFraction by remember(track.id) { mutableStateOf<Float?>(null) }
    val interaction = remember { MutableInteractionSource() }
    Slider(
        value = dragFraction ?: (positionMs.coerceIn(0, duration).toFloat() / duration),
        onValueChange = { dragFraction = it },
        onValueChangeFinished = {
            dragFraction?.let { onSeek((it * duration).toLong()) }
            dragFraction = null
        },
        interactionSource = interaction,
        thumb = { SliderDefaults.Thumb(interactionSource = interaction, thumbSize = DpSize(4.dp, 28.dp)) },
        track = { st -> SliderDefaults.Track(sliderState = st, drawStopIndicator = null, thumbTrackGapSize = 4.dp) },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val shown = dragFraction?.let { (it * duration).toLong() } ?: positionMs
        listOf(shown, track.durationMs).forEach {
            Text(
                formatTime(it),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Previous, play and next as one connected set. The sides facing play use the play button's own
 * corners, morphing along with it; the outer sides are fully round.
 */
@Composable
internal fun TransportButtons(
    isPlaying: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val round = 38.dp // half the height
    val corner by animateDpAsState(if (isPlaying) 20.dp else round, label = "playShape")
    Row(
        Modifier.fillMaxWidth().height(76.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilledTonalIconButton(
            onClick = onPrevious,
            enabled = hasPrevious,
            shape = RoundedCornerShape(topStart = round, bottomStart = round, topEnd = corner, bottomEnd = corner),
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) {
            Icon(Symbols.SkipPrevious, contentDescription = "Previous", size = 32.dp, filled = true)
        }
        FilledIconButton(
            onClick = onPlayPause,
            shape = RoundedCornerShape(corner),
            modifier = Modifier.weight(1.3f).fillMaxHeight(),
        ) {
            Icon(
                if (isPlaying) Symbols.Pause else Symbols.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                size = 38.dp,
                filled = true,
            )
        }
        FilledTonalIconButton(
            onClick = onNext,
            enabled = hasNext,
            shape = RoundedCornerShape(topStart = corner, bottomStart = corner, topEnd = round, bottomEnd = round),
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) {
            Icon(Symbols.SkipNext, contentDescription = "Next", size = 32.dp, filled = true)
        }
    }
}

/** What plays after this song. Tap to open the queue. */
@Composable
internal fun PlayingNextBar(next: Track?, loadingMore: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.75f),
        contentColor = scheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val art = rememberArtworkUrl(next)
                if (art != null) {
                    AsyncImage(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Symbols.QueueMusic, contentDescription = null)
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Playing next", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text(
                    when {
                        next != null -> "${next.title} · ${next.artistName}"
                        loadingMore -> "Finding more songs like this…"
                        else -> "Nothing yet"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (next != null && next.durationMs > 0) {
                Text(formatTime(next.durationMs), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
