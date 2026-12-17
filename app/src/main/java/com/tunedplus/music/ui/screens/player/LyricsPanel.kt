package com.tunedplus.music.ui.screens.player

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.core.model.LyricLine
import com.tunedplus.music.core.model.Lyrics
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.settings.LyricsPosition
import kotlin.math.abs

/**
 * Apple-Music-style lyrics that replace the cover when it flips. No card behind them: the lines
 * scroll over the blurred artwork and fade out at the top and bottom edges. The current line sits
 * about a third of the way down, full size and bright; the others are dimmed, slightly smaller,
 * and blurred more the further they are from it. Tap a line to jump there.
 */
@Composable
fun LyricsPanel(
    track: Track,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LyricsViewModel = hiltViewModel(),
) {
    LaunchedEffect(track.id) { viewModel.load(track) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val align = when (viewModel.lyricsPosition) {
        LyricsPosition.LEFT -> TextAlign.Start
        LyricsPosition.RIGHT -> TextAlign.End
        else -> TextAlign.Center
    }

    Box(modifier.fadingEdges(), contentAlignment = Alignment.Center) {
        when (val s = state) {
            is UiState.Loading -> Message("Finding lyrics…")
            is UiState.Empty -> Message("No lyrics for this song")
            is UiState.Error -> Message("Couldn't load lyrics")
            is UiState.Success ->
                if (s.data.synced) SyncedLyrics(s.data, positionMs, align, onSeek)
                else PlainLyrics(s.data, align)
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics, positionMs: Long, align: TextAlign, onSeek: (Long) -> Unit) {
    val lines = lyrics.lines
    val active = remember(positionMs, lines) { lines.indexOfLast { it.startMs in 0..positionMs } }
    val listState = rememberLazyListState()

    // Follow the song unless the user is reading ahead; resume 3 s after they let go.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var releasedAt by remember { mutableLongStateOf(0L) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) touched = true
        else if (touched) releasedAt = SystemClock.uptimeMillis()
    }
    var initial by remember { mutableStateOf(true) }
    LaunchedEffect(active, dragged) {
        if (dragged) return@LaunchedEffect
        val target = active.coerceAtLeast(0)
        if (initial) {
            // Opening the lyrics lands straight on the current line, without a long scroll.
            listState.scrollToItem(target)
            initial = false
        } else if (SystemClock.uptimeMillis() - releasedAt > 3000) {
            listState.animateScrollToItem(target)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Top padding puts the item at index 0 of the viewport about a third of the way down.
        val anchor = maxHeight * 0.3f
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = anchor, bottom = maxHeight * 0.6f),
        ) {
            itemsIndexed(lines, key = { i, l -> "$i-${l.startMs}" }) { i, line ->
                val next = lines.getOrNull(i + 1)?.startMs
                LyricRow(
                    line = line,
                    distance = if (active < 0) i + 1 else abs(i - active),
                    isActive = i == active,
                    isPast = i < active,
                    breakLongEnough = next != null && next - line.startMs > 3000,
                    align = align,
                    onClick = { onSeek(line.startMs) },
                )
            }
            item(key = "source") { SourceCredit(lyrics.sourceName, align) }
        }
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    distance: Int,
    isActive: Boolean,
    isPast: Boolean,
    breakLongEnough: Boolean,
    align: TextAlign,
    onClick: () -> Unit,
) {
    val springy = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow)
    val alpha by animateFloatAsState(
        when {
            isActive -> 1f
            isPast -> 0.28f
            else -> 0.42f
        },
        springy, label = "lyricAlpha",
    )
    val scale by animateFloatAsState(if (isActive) 1f else 0.93f, springy, label = "lyricScale")
    val blurDp by animateFloatAsState(if (isActive) 0f else (distance.coerceAtMost(4) * 1.1f), tween(400), label = "lyricBlur")
    val origin = when (align) {
        TextAlign.Start -> TransformOrigin(0f, 0.5f)
        TextAlign.End -> TransformOrigin(1f, 0.5f)
        else -> TransformOrigin(0.5f, 0.5f)
    }
    val rowModifier = Modifier
        .fillMaxWidth()
        .graphicsLayer {
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            transformOrigin = origin
        }
        .then(
            // Real blur needs Android 12+; older devices rely on the dimming alone.
            if (Build.VERSION.SDK_INT >= 31 && blurDp > 0.05f) Modifier.blur(blurDp.dp, BlurredEdgeTreatment.Unbounded)
            else Modifier
        )
        .clip(MaterialTheme.shapes.medium)
        .clickable(onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 10.dp)

    if (line.text.isBlank()) {
        // Instrumental break: three breathing dots while it's the current line.
        if (!breakLongEnough && !isActive) return
        val horizontal = when (align) {
            TextAlign.Start -> Arrangement.Start
            TextAlign.End -> Arrangement.End
            else -> Arrangement.Center
        }
        Row(rowModifier, horizontalArrangement = horizontal) { BreathingDots(animate = isActive) }
        return
    }

    Text(
        line.text,
        modifier = rowModifier,
        textAlign = align,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 26.sp,
        lineHeight = 33.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun BreathingDots(animate: Boolean) {
    val transition = rememberInfiniteTransition(label = "dots")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val s by transition.animateFloat(
                initialValue = 0.6f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(700, delayMillis = i * 160), RepeatMode.Reverse),
                label = "dot$i",
            )
            val k = if (animate) s else 0.7f
            Box(
                Modifier
                    .size(10.dp)
                    .graphicsLayer { scaleX = k; scaleY = k; alpha = k }
                    .background(MaterialTheme.colorScheme.onSurface, CircleShape)
            )
        }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, align: TextAlign) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = maxHeight * 0.12f, bottom = maxHeight * 0.25f),
        ) {
            itemsIndexed(lyrics.lines) { _, line ->
                Text(
                    line.text,
                    fontSize = 22.sp,
                    lineHeight = 29.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            item(key = "source") { SourceCredit(lyrics.sourceName, align) }
        }
    }
}

@Composable
private fun SourceCredit(name: String, align: TextAlign) {
    if (name.isBlank()) return
    Text(
        "Lyrics from $name",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
    )
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

/** Fades content out at the top and bottom instead of clipping it against an edge. */
private fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.1f to Color.Black,
                0.82f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
