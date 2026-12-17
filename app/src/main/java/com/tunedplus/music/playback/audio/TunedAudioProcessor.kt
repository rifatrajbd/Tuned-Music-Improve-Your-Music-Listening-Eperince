package com.tunedplus.music.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Tuned's audio stage, running inside ExoPlayer on every song from every source:
 *
 *  1. **Headphone EQ** — an AutoEq parametric profile (preamp + peaking / shelf filters).
 *  2. **Loudness normalization** — measures each song's loudness as it plays (ITU-R BS.1770:
 *     K-weighting, 400 ms blocks, absolute and relative gating) and steers a slow gain toward
 *     [TARGET_LUFS]. Once a song has been measured, replays start at the right level at once.
 *  3. **Soft limiter** — peaks above −1 dBFS are rounded off instead of clipping, so boosting a
 *     quiet song or an EQ bass lift never crackles.
 *
 * Everything is configured from the main thread through volatile fields and picked up on the
 * playback thread at the start of the next buffer.
 */
@UnstableApi
class TunedAudioProcessor : BaseAudioProcessor() {

    // ---- control surface (main thread) ------------------------------------------------------

    @Volatile var normalizationEnabled: Boolean = false

    @Volatile private var requestedEq: EqProfile? = null
    @Volatile private var eqVersion = 0

    /** Set (or clear with null) the headphone EQ. */
    fun setEq(profile: EqProfile?) {
        requestedEq = profile
        eqVersion++
    }

    @Volatile private var pendingStart: TrackStart? = null
    private class TrackStart(val knownLufs: Double?)

    /** A new song began; [knownLufs] is its measured loudness from an earlier play, if any. */
    fun startTrack(knownLufs: Double?) { pendingStart = TrackStart(knownLufs) }

    /** Integrated loudness of the current song so far, once there's enough to trust. */
    @Volatile var measuredLufs: Double? = null
        private set

    // ---- playback-thread state ----------------------------------------------------------------

    private var channels = 2
    private var sampleRate = 44_100
    private var isFloat = false

    private var appliedEqVersion = -1
    private var eqPreamp = 1.0
    private var eqFilters: Array<Array<Biquad>> = emptyArray() // [channel][band]
    private var kShelf: Array<Biquad> = emptyArray()
    private var kHighPass: Array<Biquad> = emptyArray()

    private var gain = 1.0
    private var targetGain = 1.0
    private var smoothing = 0.0

    private var blockFrames = 0
    private var blockPos = 0
    private var blockSum = 0.0
    private val blocks = DoubleArray(MAX_BLOCKS)
    private var blockCount = 0
    private var knownLufs: Double? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        kShelf = Array(channels) { Biquad.highShelf(sampleRate, 1681.97, 4.0, 0.7071) }
        kHighPass = Array(channels) { Biquad.highPass(sampleRate, 38.13, 0.5003) }
        smoothing = 1.0 - exp(-1.0 / (GAIN_TIME_CONSTANT_S * sampleRate))
        blockFrames = (sampleRate * 0.4).toInt()
        appliedEqVersion = -1 // rebuild for the new sample rate
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        applyPendingChanges()
        val out = replaceOutputBuffer(size)
        val frame = DoubleArray(channels)
        val bytesPerSample = if (isFloat) 4 else 2

        while (inputBuffer.remaining() >= channels * bytesPerSample) {
            for (c in 0 until channels) {
                frame[c] = if (isFloat) inputBuffer.getFloat().toDouble() else inputBuffer.getShort() / 32768.0
            }

            // 1. Headphone EQ
            if (eqFilters.isNotEmpty()) {
                for (c in 0 until channels) {
                    var x = frame[c] * eqPreamp
                    for (f in eqFilters[c]) x = f.process(x)
                    frame[c] = x
                }
            }

            // 2. Loudness measurement (on what the listener hears before our gain)
            var power = 0.0
            for (c in 0 until channels) {
                val k = kHighPass[c].process(kShelf[c].process(frame[c]))
                power += k * k
            }
            blockSum += power
            if (++blockPos >= blockFrames) onBlock(blockSum / blockPos)

            gain += (targetGain - gain) * smoothing

            // 3. Gain + soft limiter
            for (c in 0 until channels) {
                val y = softClip(frame[c] * gain)
                if (isFloat) out.putFloat(y.toFloat())
                else out.putShort((y * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }

    private fun applyPendingChanges() {
        pendingStart?.let { start ->
            pendingStart = null
            blockCount = 0; blockPos = 0; blockSum = 0.0
            measuredLufs = null
            knownLufs = start.knownLufs
            // A song we've measured before starts at its right level straight away; otherwise
            // keep the previous song's gain until there's enough of this one to measure.
            start.knownLufs?.let { targetGain = gainFor(it) }
        }
        if (!normalizationEnabled) targetGain = 1.0

        val version = eqVersion
        if (version != appliedEqVersion) {
            appliedEqVersion = version
            val profile = requestedEq
            if (profile == null || profile.bands.isEmpty()) {
                eqFilters = emptyArray(); eqPreamp = 1.0
            } else {
                eqPreamp = dbToLinear(profile.preampDb)
                eqFilters = Array(channels) { profile.bands.map { it.toBiquad(sampleRate) }.toTypedArray() }
            }
        }
    }

    private fun onBlock(meanSquare: Double) {
        blockPos = 0; blockSum = 0.0
        val lufs = -0.691 + 10 * log10(meanSquare.coerceAtLeast(1e-12))
        if (lufs <= ABSOLUTE_GATE || blockCount >= MAX_BLOCKS) return
        blocks[blockCount++] = meanSquare
        if (blockCount < MIN_BLOCKS) return

        // Relative gate: drop blocks more than 10 LU below the ungated average (BS.1770-4).
        var sum = 0.0
        for (i in 0 until blockCount) sum += blocks[i]
        val relativeGate = -0.691 + 10 * log10(sum / blockCount) - 10.0
        var gatedSum = 0.0; var gatedCount = 0
        for (i in 0 until blockCount) {
            if (-0.691 + 10 * log10(blocks[i]) > relativeGate) { gatedSum += blocks[i]; gatedCount++ }
        }
        if (gatedCount == 0) return
        val integrated = -0.691 + 10 * log10(gatedSum / gatedCount)
        measuredLufs = integrated
        // Trust a fresh measurement over the remembered one only once it has settled a bit.
        if (normalizationEnabled && (knownLufs == null || blockCount >= SETTLED_BLOCKS)) {
            targetGain = gainFor(integrated)
        }
    }

    override fun onFlush() {
        // Seek or discontinuity: clear filter memories so no stale ringing leaks through.
        kShelf.forEach { it.reset() }
        kHighPass.forEach { it.reset() }
        eqFilters.forEach { bands -> bands.forEach { it.reset() } }
    }

    override fun onReset() {
        gain = 1.0; targetGain = 1.0
        blockCount = 0; blockPos = 0; blockSum = 0.0
        measuredLufs = null; knownLufs = null
        eqFilters = emptyArray(); appliedEqVersion = -1
    }

    private fun gainFor(lufs: Double) = dbToLinear((TARGET_LUFS - lufs).coerceIn(MAX_CUT_DB, MAX_BOOST_DB))

    companion object {
        const val TARGET_LUFS = -14.0
        private const val MAX_BOOST_DB = 9.0
        private const val MAX_CUT_DB = -12.0
        private const val ABSOLUTE_GATE = -70.0
        private const val MIN_BLOCKS = 6        // ~2.4 s before the first estimate
        private const val SETTLED_BLOCKS = 75   // ~30 s
        private const val MAX_BLOCKS = 6000     // ~40 min
        private const val GAIN_TIME_CONSTANT_S = 1.5
        private const val LIMIT = 0.891         // −1 dBFS

        fun dbToLinear(db: Double) = 10.0.pow(db / 20.0)

        private fun softClip(x: Double): Double {
            val a = abs(x)
            if (a <= LIMIT) return x
            return sign(x) * (LIMIT + (1 - LIMIT) * tanh((a - LIMIT) / (1 - LIMIT)))
        }
    }
}

/** One AutoEq profile: "Preamp: -6.2 dB" plus "Filter n: ON PK Fc 105 Hz Gain 5.5 dB Q 0.70" lines. */
data class EqProfile(val preampDb: Double, val bands: List<EqBand>) {
    companion object {
        private val PREAMP = Regex("""Preamp:\s*(-?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE)
        private val FILTER = Regex(
            """Filter\s+\d+:\s*ON\s+(PK|PEQ|LSC|LS|HSC|HS)\s+Fc\s+([\d.]+)\s*Hz\s+Gain\s+(-?[\d.]+)\s*dB\s+Q\s+([\d.]+)""",
            RegexOption.IGNORE_CASE,
        )

        fun parse(text: String): EqProfile? {
            if (text.isBlank()) return null
            val preamp = PREAMP.find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val bands = FILTER.findAll(text).mapNotNull { m ->
                val type = when (m.groupValues[1].uppercase()) {
                    "PK", "PEQ" -> EqBand.Type.PEAK
                    "LSC", "LS" -> EqBand.Type.LOW_SHELF
                    else -> EqBand.Type.HIGH_SHELF
                }
                val fc = m.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
                val g = m.groupValues[3].toDoubleOrNull() ?: return@mapNotNull null
                val q = m.groupValues[4].toDoubleOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                EqBand(type, fc, g, q)
            }.toList()
            return if (bands.isEmpty()) null else EqProfile(preamp, bands)
        }
    }
}

data class EqBand(val type: Type, val fc: Double, val gainDb: Double, val q: Double) {
    enum class Type { PEAK, LOW_SHELF, HIGH_SHELF }

    fun toBiquad(sampleRate: Int): Biquad = when (type) {
        Type.PEAK -> Biquad.peaking(sampleRate, fc, gainDb, q)
        Type.LOW_SHELF -> Biquad.lowShelf(sampleRate, fc, gainDb, q)
        Type.HIGH_SHELF -> Biquad.highShelf(sampleRate, fc, gainDb, q)
    }
}

/** Second-order IIR filter (RBJ Audio EQ Cookbook), transposed direct form II. */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun reset() { z1 = 0.0; z2 = 0.0 }

    companion object {
        private fun w0(fs: Int, fc: Double) = 2 * Math.PI * fc.coerceIn(10.0, fs * 0.45) / fs

        private fun of(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
            Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

        fun peaking(fs: Int, fc: Double, gainDb: Double, q: Double): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(fs, fc); val alpha = sin(w) / (2 * q); val c = cos(w)
            return of(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
        }

        fun lowShelf(fs: Int, fc: Double, gainDb: Double, q: Double): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(fs, fc); val alpha = sin(w) / (2 * q); val c = cos(w)
            val s = 2 * sqrt(a) * alpha
            return of(
                a * ((a + 1) - (a - 1) * c + s), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - s),
                (a + 1) + (a - 1) * c + s, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - s,
            )
        }

        fun highShelf(fs: Int, fc: Double, gainDb: Double, q: Double): Biquad {
            val a = 10.0.pow(gainDb / 40); val w = w0(fs, fc); val alpha = sin(w) / (2 * q); val c = cos(w)
            val s = 2 * sqrt(a) * alpha
            return of(
                a * ((a + 1) + (a - 1) * c + s), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - s),
                (a + 1) - (a - 1) * c + s, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - s,
            )
        }

        fun highPass(fs: Int, fc: Double, q: Double): Biquad {
            val w = w0(fs, fc); val alpha = sin(w) / (2 * q); val c = cos(w)
            return of((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }
    }
}

