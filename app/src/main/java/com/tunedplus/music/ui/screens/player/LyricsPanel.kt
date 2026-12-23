package com.tunedplus.music.ui.screens.player

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.delay
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.core.model.LyricLine
import com.tunedplus.music.core.model.Lyrics
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.settings.LyricsPosition
import com.tunedplus.music.playback.SongClock

/**
 * Apple-Music-style lyrics that replace the cover when it flips. No card behind them: the lines
 * scroll over the blurred artwork and fade out at the top and bottom edges. The current line sits
 * about a third of the way down, full size and bright; the others are dimmed, slightly smaller,
 * and blurred more the further they are from it. Tap a line to jump there; long-press the line being sung to sync the lyrics to the song.
 */
@Composable
fun LyricsPanel(
    track: Track,
    clock: SongClock,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LyricsViewModel = hiltViewModel(),
) {
    LaunchedEffect(track.id) { viewModel.load(track, clock.length()) }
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
                        clock = clock,
                        offsetMs = offsetMs,
                        align = align,
                        onSeek = onSeek,
                        onSync = { line -> viewModel.syncTo(track, line, clock.position()) },
                    )
                    if (offsetMs != 0L) SyncChip(offsetMs, onReset = { viewModel.resetOffset(track) })
                } else PlainLyrics(s.data, align)
        }
    }
}

/**
 * Apple-Music-style motion. The lines aren't one scrolling list: every line has its own spring,
 * and when the song moves on, the lines below the current one start a little later the further
 * down they are, so the text flows up in a gentle wave instead of sliding as a block
 * (see [LyricMotion]). Drag to read ahead; the lyrics glide back to the song 3 s after you let go.
 */
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    clock: SongClock,
    offsetMs: Long,
    align: TextAlign,
    onSeek: (Long) -> Unit,
    onSync: (LyricLine) -> Unit,
) {
    val lines = lyrics.lines
    // The line being sung, in the lyrics' clock (music videos often run ahead with an intro).
    fun lineAt(songMs: Long): Int {
        val t = songMs - offsetMs + LEAD_MS
        return lines.indexOfLast { it.startMs in 0..t }
    }
    var active by remember(lines) { mutableIntStateOf(lineAt(clock.position())) }
    val motion = remember(lines) { LyricMotion(count = lines.size + 1, startLine = active) } // + the credit

    LaunchedEffect(motion) { motion.run() }
    LaunchedEffect(motion, offsetMs) {
        while (true) {
            val now = clock.position()
            val line = lineAt(now)
            // The player corrects its clock now and then: a tiny step back isn't a seek.
            val jitter = line == active - 1 && lines[active].startMs - (now - offsetMs + LEAD_MS) < 300
            if (line != active && !jitter) {
                active = line
                motion.moveTo(line)
            }
            // Wake up exactly when the next line starts; look sooner in case of a seek or pause.
            val untilNext = lines.getOrNull(line + 1)?.let { it.startMs - (now - offsetMs + LEAD_MS) }
            delay((untilNext ?: 100L).coerceIn(8L, 100L))
        }
    }

    // Glide back to the song a few seconds after the reader lets go.
    var touches by remember(lines) { mutableIntStateOf(0) }
    var dragging by remember(lines) { mutableStateOf(false) }
    LaunchedEffect(motion, touches, dragging) {
        if (dragging || !motion.reading) return@LaunchedEffect
        delay(3000)
        motion.backToSong()
    }

    val decay = rememberSplineBasedDecay<Float>()
    val origin = when (align) {
        TextAlign.Start -> TransformOrigin(0f, 0.5f)
        TextAlign.End -> TransformOrigin(1f, 0.5f)
        else -> TransformOrigin(0.5f, 0.5f)
    }
    Layout(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { motion.dragBy(it) },
                onDragStarted = { dragging = true; motion.startReading() },
                onDragStopped = { velocity ->
                    motion.fling(velocity, decay)
                    dragging = false
                    touches++
                },
            ),
        content = {
            lines.forEachIndexed { i, line ->
                val next = lines.getOrNull(i + 1)?.startMs
                // Always one layout child per line, even when a short instrumental gap draws
                // nothing: children are paired with lines by index.
                Box {
                    LyricRow(
                        line = line,
                        isActive = { i == active },
                        longBreak = next != null && next - line.startMs > 3000,
                        align = align,
                        onClick = { motion.backToSong(); onSeek(line.startMs + offsetMs) },
                        onLongClick = { onSync(line) },
                    )
                }
            }
            Box { SourceCredit(lyrics.sourceName, align) }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        motion.onMeasured(IntArray(placeables.size) { placeables[it].height }, constraints.maxHeight)
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Every line sits at the top; its layer moves it, so motion never re-lays anything out.
            placeables.forEachIndexed { i, p ->
                p.placeWithLayer(0, 0) { with(motion) { applyLine(i, origin) } }
            }
        }
    }
}

/** Lines light up just before they're sung: the change takes a moment to be seen. */
private const val LEAD_MS = 150L

@Composable
private fun LyricRow(
    line: LyricLine,
    isActive: () -> Boolean,
    longBreak: Boolean,
    align: TextAlign,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    if (line.text.isBlank() && !longBreak) return
    val rowModifier = Modifier
        .fillMaxWidth()
        .clip(MaterialTheme.shapes.medium)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = 8.dp, vertical = 10.dp)

    if (line.text.isBlank()) {
        // Instrumental break: three dots, breathing while it's the current line.
        val horizontal = when (align) {
            TextAlign.Start -> Arrangement.Start
            TextAlign.End -> Arrangement.End
            else -> Arrangement.Center
        }
        Row(rowModifier, horizontalArrangement = horizontal) { BreathingDots(animate = isActive()) }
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
        // Glyphs move by fractions of a pixel instead of hopping between whole ones.
        style = LocalTextStyle.current.copy(textMotion = TextMotion.Animated),
    )
}

@Composable
private fun BreathingDots(animate: Boolean) {
    // No running animation for breaks that aren't playing.
    val sizes: List<State<Float>>? = if (!animate) null else {
        val transition = rememberInfiniteTransition(label = "dots")
        List(3) { i ->
            transition.animateFloat(
                initialValue = 0.6f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(700, delayMillis = i * 160), RepeatMode.Reverse),
                label = "dot$i",
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            Box(
                Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        val k = sizes?.get(i)?.value ?: 0.7f
                        scaleX = k; scaleY = k; alpha = k
                    }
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
