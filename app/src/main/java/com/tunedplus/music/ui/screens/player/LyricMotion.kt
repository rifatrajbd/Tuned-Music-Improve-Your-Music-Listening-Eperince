package com.tunedplus.music.ui.screens.player

import android.os.Build
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Moves the synced lyrics. One frame loop drives every line: each has its own spring, which keeps
 * its speed when the song moves on again before the last move is done, so fast lyrics flow instead
 * of stopping and starting. The numbers are plain arrays that only the lines' layer blocks read,
 * so a frame re-positions layers without recomposing or measuring any text.
 */
internal class LyricMotion(private val count: Int, startLine: Int) {
    private val y = FloatArray(count)
    private val speed = FloatArray(count)
    private val target = FloatArray(count)
    private val nextTarget = FloatArray(count)
    /** When the line leaves for [nextTarget] (ms, frame clock); NaN = it already did. */
    private val leavesAt = FloatArray(count) { Float.NaN }
    /** 0 = a dimmed line, 1 = the line being sung. */
    private val focus = FloatArray(count)
    /** How far out of focus the line is, in steps of distance from the current one. */
    private val blur = FloatArray(count)

    private var tops = IntArray(count)
    private var heights = IntArray(count)
    private var viewport = 0
    private var anchor = 0

    /** The line being sung, or -1 before the first one. */
    private var current = startLine
    /** The line the text is lined up on: stays put while the listener reads elsewhere. */
    private var alignedTo = startLine.coerceAtLeast(0)
    /** How far the listener dragged the text away from the song. */
    private var scroll = 0f
    var reading = false
        private set

    private var clock = 0f
    private var waveWaiting = false
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var frame by mutableIntStateOf(0)

    /** Called while measuring: line the text up at once when it's first shown or changes size. */
    fun onMeasured(newHeights: IntArray, newViewport: Int) {
        if (newViewport == viewport && newHeights.contentEquals(heights)) return
        heights = newHeights
        viewport = newViewport
        anchor = (viewport * 0.28f).roundToInt()
        for (i in 1 until count) tops[i] = tops[i - 1] + heights[i - 1]
        for (i in 0 until count) {
            target[i] = restingPlace(i)
            y[i] = target[i]
            speed[i] = 0f
            leavesAt[i] = Float.NaN
            focus[i] = if (i == current) 1f else 0f
            blur[i] = blurTarget(i)
        }
    }

    private fun restingPlace(i: Int) = (anchor - tops[alignedTo] + tops[i]).toFloat()

    private fun blurTarget(i: Int): Float = when {
        reading || i == current -> 0f
        current < 0 -> (i + 1).coerceAtMost(4).toFloat()
        else -> abs(i - current).coerceAtMost(4).toFloat()
    }

    /** The song reached [line]. */
    fun moveTo(line: Int) {
        if (line == current) return
        current = line
        if (!reading) align(wave = true)
        wake.trySend(Unit)
    }

    private fun align(wave: Boolean) {
        alignedTo = current.coerceAtLeast(0)
        if (viewport == 0) return
        // A big seek: land on the line instead of racing through the whole song.
        if (abs(restingPlace(alignedTo) - y[alignedTo]) > viewport * 1.2f) {
            for (i in 0 until count) {
                y[i] = restingPlace(i); target[i] = y[i]; speed[i] = 0f; leavesAt[i] = Float.NaN
            }
            return
        }
        for (i in 0 until count) {
            nextTarget[i] = restingPlace(i)
            // The wave: lines below the current one leave a little later the further down they are.
            // A line that is still waiting keeps its earlier start, so it can't be held back forever.
            val leave = clock + if (wave) (i - alignedTo + 1).coerceIn(0, 9) * 38f else 0f
            leavesAt[i] = if (leavesAt[i].isNaN()) leave else minOf(leavesAt[i], leave)
        }
        waveWaiting = true
    }

    fun startReading() {
        reading = true
        wake.trySend(Unit)
    }

    /** Follow the finger, but not past the first or last line. Returns the distance used. */
    fun dragBy(delta: Float): Float {
        val before = scroll
        val top = tops[alignedTo].toFloat()
        scroll = (scroll + delta).coerceIn(top - tops[count - 1], top)
        frame++
        return scroll - before
    }

    /** Let go of the text: it coasts to a stop. */
    suspend fun fling(velocity: Float, decay: DecayAnimationSpec<Float>) {
        var last = 0f
        AnimationState(initialValue = 0f, initialVelocity = velocity).animateDecay(decay) {
            val delta = value - last
            last = value
            if (abs(dragBy(delta) - delta) > 0.5f) cancelAnimation() // reached the end
        }
    }

    /** Glide from wherever the listener was reading back to the song. */
    fun backToSong() {
        if (!reading) return
        for (i in 0 until count) y[i] += scroll
        scroll = 0f
        reading = false
        align(wave = false)
        frame++
        wake.trySend(Unit)
    }

    /** Runs the frames, and only while something moves. */
    suspend fun run() {
        val still = currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
        while (true) {
            wake.receive()
            var last = 0L
            var moving = true
            while (moving) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 0.008f else ((now - last) / 1e9f).coerceIn(0f, 0.064f)
                    last = now
                    moving = if (still) { settle(); false } else step(dt)
                    frame++
                }
            }
        }
    }

    /** Animations are switched off on this phone: go straight to the end. */
    private fun settle() {
        for (i in 0 until count) {
            if (!leavesAt[i].isNaN()) target[i] = nextTarget[i]
            leavesAt[i] = Float.NaN
            y[i] = target[i]; speed[i] = 0f
            focus[i] = if (i == current) 1f else 0f
            blur[i] = blurTarget(i)
        }
    }

    private fun step(dt: Float): Boolean {
        clock += dt * 1000f
        var moving = false
        if (waveWaiting) {
            waveWaiting = false
            for (i in 0 until count) {
                if (leavesAt[i].isNaN()) continue
                if (clock >= leavesAt[i]) {
                    target[i] = nextTarget[i]
                    leavesAt[i] = Float.NaN
                } else {
                    waveWaiting = true
                    moving = true
                }
            }
        }
        // Small fixed steps keep the springs stable when a frame comes late.
        val steps = (dt / 0.004f).toInt() + 1
        val h = dt / steps
        val focusEase = 1f - exp(-dt * 9f)
        val blurEase = 1f - exp(-dt * 7f)
        for (i in 0 until count) {
            var p = y[i] - target[i]
            var v = speed[i]
            if (p != 0f || v != 0f) {
                repeat(steps) {
                    v += (-STIFFNESS * p - DAMPING * v) * h
                    p += v * h
                }
                if (abs(p) < 0.3f && abs(v) < 6f) { p = 0f; v = 0f } else moving = true
                y[i] = target[i] + p
                speed[i] = v
            }
            val f = if (i == current) 1f else 0f
            if (focus[i] != f) {
                focus[i] += (f - focus[i]) * focusEase
                if (abs(f - focus[i]) < 0.004f) focus[i] = f else moving = true
            }
            val b = blurTarget(i)
            if (blur[i] != b) {
                blur[i] += (b - blur[i]) * blurEase
                if (abs(b - blur[i]) < 0.04f) blur[i] = b else moving = true
            }
        }
        if (!moving) clock = 0f // nothing is waiting: keeps the float precise all session long
        return moving
    }

    /** Position and look of line [i]; runs in its layer block, every frame it moves. */
    fun GraphicsLayerScope.applyLine(i: Int, origin: TransformOrigin) {
        frame // redraw on every step
        val top = y[i] + scroll
        translationY = top
        if (top + heights[i] < -MARGIN || top > viewport + MARGIN) {
            alpha = 0f
            renderEffect = null
            return
        }
        val rest = if (i < current) 0.28f else 0.42f
        alpha = rest + (1f - rest) * focus[i]
        val s = 0.93f + 0.07f * focus[i]
        scaleX = s
        scaleY = s
        transformOrigin = origin
        // Real blur needs Android 12+; older phones rely on the dimming alone.
        if (Build.VERSION.SDK_INT >= 31) {
            val level = (blur[i] * BLUR_LEVELS_PER_LINE).roundToInt()
            renderEffect = if (level == 0) null else blurOf(level, density)
        }
    }

    /** A few fixed strengths, shared by all lines: making new effects every frame is slow. */
    private val blurs = arrayOfNulls<BlurEffect>(4 * BLUR_LEVELS_PER_LINE + 1)
    private fun blurOf(level: Int, density: Float): BlurEffect = blurs[level] ?: run {
        val radius = level * 1.1f / BLUR_LEVELS_PER_LINE * density
        BlurEffect(radius, radius, TileMode.Decal).also { blurs[level] = it }
    }

    private companion object {
        const val STIFFNESS = 85f
        /** Just under critical: arrives softly, with a hint of life. */
        const val DAMPING = 16.2f
        const val MARGIN = 40f
        const val BLUR_LEVELS_PER_LINE = 3
    }
}
