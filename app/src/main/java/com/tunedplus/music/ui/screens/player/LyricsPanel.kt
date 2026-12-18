package com.tunedplus.music.ui.screens.player

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
 * and blurred more the further they are from it. Tap a line to jump there; long-press the line being sung to sync the lyrics to the song.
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
                if (s.data.synced) {
                    val offsetMs by viewModel.offsetMs.collectAsStateWithLifecycle()
                    SyncedLyrics(
                        lyrics = s.data,
                        positionMs = positionMs,
                        offsetMs = offsetMs,
                        align = align,
                        onSeek = onSeek,
                        onSync = { line -> viewModel.syncTo(track, line, positionMs) },
                    )
                    if (offsetMs != 0L) SyncChip(offsetMs, onReset = { viewModel.resetOffset(track) })
                } else PlainLyrics(s.data, align)
        }
    }
}

/**
 * Apple-Music-style motion. The lines aren't one scrolling list: every line has its own spring,
 * and when the song moves on, the lines below the current one start a little later the further
 * down they are, so the text flows up in a gentle wave instead of sliding as a block.
 * Drag to read ahead; the lyrics glide back to the song 3 s after you let go.
 */
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    positionMs: Long,
    offsetMs: Long,
    align: TextAlign,
    onSeek: (Long) -> Unit,
    onSync: (LyricLine) -> Unit,
) {
    val lines = lyrics.lines
    // The song's time in the lyrics' clock (music videos often run ahead with an intro).
    val lyricTime = positionMs - offsetMs
    val active = remember(lyricTime, lines) { lines.indexOfLast { it.startMs in 0..lyricTime } }
    val count = lines.size + 1 // + the "Lyrics from" credit

    val heights = remember(lines) { mutableStateListOf(*Array(count) { 0 }) }
    val ys = remember(lines) { List(count) { Animatable(0f) } }
    var userOffset by remember(lines) { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var releasedAt by remember { mutableLongStateOf(0L) }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val anchor = constraints.maxHeight * 0.28f
        val measured = heights.any { it > 0 }
        var placedOnce by remember(lines) { mutableStateOf(false) }
        var lastActive by remember(lines) { mutableIntStateOf(active) }

        LaunchedEffect(active, measured, heights.sum()) {
            if (!measured) return@LaunchedEffect
            val focus = active.coerceAtLeast(0)
            val tops = FloatArray(count)
            for (i in 1 until count) tops[i] = tops[i - 1] + heights[i - 1]
            val jump = abs(focus - lastActive) > 6
            lastActive = focus
            coroutineScope {
                for (i in 0 until count) {
                    val target = anchor - tops[focus] + tops[i]
                    if (!placedOnce || jump) {
                        // First show or a big seek: land straight on the current line.
                        ys[i].snapTo(target)
                    } else {
                        launch {
                            // The wave: lines below the current one leave a little later.
                            delay(((i - focus + 1).coerceIn(0, 12) * 45).toLong())
                            ys[i].animateTo(target, spring(dampingRatio = 0.86f, stiffness = 70f))
                        }
                    }
                }
            }
            placedOnce = true
        }

        // Glide back to the song a few seconds after the reader lets go.
        LaunchedEffect(dragging, releasedAt) {
            if (dragging || userOffset == 0f) return@LaunchedEffect
            delay(3000)
            animate(userOffset, 0f, animationSpec = spring(dampingRatio = 0.9f, stiffness = 60f)) { v, _ -> userOffset = v }
        }

        Layout(
            modifier = Modifier
                .fillMaxSize()
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { d -> userOffset += d },
                    onDragStarted = { dragging = true },
                    onDragStopped = { dragging = false; releasedAt = SystemClock.uptimeMillis() },
                ),
            content = {
                lines.forEachIndexed { i, line ->
                    val next = lines.getOrNull(i + 1)?.startMs
                    // Always one layout child per line, even when a short instrumental gap draws
                    // nothing: the placement below pairs children with lines by index, so a
                    // missing child shifted every later line onto its neighbour.
                    Box(Modifier.onSizeChanged { heights[i] = it.height }) {
                        LyricRow(
                            line = line,
                            distance = if (active < 0) i + 1 else abs(i - active),
                            isActive = i == active,
                            isPast = i < active,
                            breakLongEnough = next != null && next - line.startMs > 3000,
                            align = align,
                            onClick = { userOffset = 0f; onSeek(line.startMs + offsetMs) },
                            onLongClick = { onSync(line) },
                        )
                    }
                }
                Box(Modifier.onSizeChanged { heights[lines.size] = it.height }) {
                    SourceCredit(lyrics.sourceName, align)
                }
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
            val placeables = measurables.map { it.measure(loose) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                val h = constraints.maxHeight
                placeables.forEachIndexed { i, p ->
                    val y = ys.getOrNull(i)?.value?.plus(userOffset) ?: return@forEachIndexed
                    if (y + p.height > -h && y < 2 * h) p.place(0, y.roundToInt())
                }
            }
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
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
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
    val rowModifier = modifier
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
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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

/** Shown while the lyrics are shifted for this song: how much, and a way back. */
@Composable
private fun BoxScope.SyncChip(offsetMs: Long, onReset: () -> Unit) {
    val seconds = "%+.1f s".format(offsetMs / 1000f)
    Surface(
        onClick = onReset,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
        // Above the faded bottom edge, so it stays crisp.
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
    ) {
        Text(
            "Lyrics synced $seconds · Reset",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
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
