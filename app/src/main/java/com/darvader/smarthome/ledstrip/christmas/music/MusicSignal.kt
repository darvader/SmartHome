package com.darvader.smarthome.ledstrip.christmas.music

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * What the music effects on the tree screen are drawn from: the microphone while the phone
 * listens, and an invented steady beat otherwise, so the effect buttons have something to show.
 * Levels rise at once and sink slowly, like on the tree's controller.
 */
object MusicSignal {
    const val SHELLS = 4
    private const val FALL_PER_SECOND = 2.4f
    private const val HUE_STEP = 0.31f

    /** One moment of music. */
    class Frame {
        val bands = FloatArray(MusicAnalyser.BANDS)
        var bass = 0f
        var treble = 0f
        /** 1 on a beat, gone a quarter of a second later. */
        var beat = 0f
        /** Colour of the latest beat, 0..1. */
        var hue = 0f
        /** Seconds since each of the last beats, or -1 when there is none. */
        val shellAge = FloatArray(SHELLS) { -1f }
        val shellHue = FloatArray(SHELLS)
    }

    /** Whether the microphone is feeding the signal. */
    @Volatile
    var live = false
        private set

    private val lock = Any()
    private val bands = FloatArray(MusicAnalyser.BANDS)
    private var bass = 0f
    private var treble = 0f
    private var hue = 0f
    private var beats = 0
    private val beatAtNs = LongArray(SHELLS)
    private val beatHue = FloatArray(SHELLS)
    private var nextBeat = 0

    fun start() = synchronized(lock) {
        bands.fill(0f)
        bass = 0f
        treble = 0f
        beatAtNs.fill(0L)
        beats = -1
        live = true
    }

    fun stop() {
        live = false
    }

    /** Called from the listening thread after every analysis. */
    fun update(analyser: MusicAnalyser) = synchronized(lock) {
        val fall = FALL_PER_SECOND * analyser.hopSeconds
        for (b in bands.indices) bands[b] = max(analyser.bands[b], bands[b] - fall)
        bass = max(analyser.bass, bass - fall)
        treble = max(analyser.treble, treble - fall)
        if (beats >= 0 && analyser.beatCount != beats) {
            hue = (hue + HUE_STEP) % 1f
            beatAtNs[nextBeat] = System.nanoTime()
            beatHue[nextBeat] = hue
            nextBeat = (nextBeat + 1) % SHELLS
        }
        beats = analyser.beatCount
    }

    /** Fills [into] for the moment [t] (seconds on the effect's own clock) and returns it. */
    fun frame(t: Float, into: Frame): Frame {
        if (live) heard(into) else invented(t, into)
        return into
    }

    private fun heard(into: Frame) = synchronized(lock) {
        bands.copyInto(into.bands)
        into.bass = bass
        into.treble = treble
        into.hue = hue
        val now = System.nanoTime()
        var youngest = Float.MAX_VALUE
        for (k in 0 until SHELLS) {
            val age = if (beatAtNs[k] == 0L) -1f else (now - beatAtNs[k]) / 1e9f
            into.shellAge[k] = age
            into.shellHue[k] = beatHue[k]
            if (age in 0f..youngest) youngest = age
        }
        into.beat = if (youngest == Float.MAX_VALUE) 0f else exp(-youngest * 9f)
    }

    /** Two beats a second, a bass drum on each and something bright in between. */
    private fun invented(t: Float, into: Frame) {
        val period = 0.5f
        val count = floor(t / period)
        val since = t - count * period
        val drum = exp(-since * 7f)
        val between = exp(-((since + period / 2f) % period) * 10f)
        for (b in into.bands.indices) {
            into.bands[b] = when {
                b < 4 -> drum * (1f - 0.12f * b)
                b < 11 -> 0.3f + 0.3f * sin(t * 2.1f + b * 1.3f) + 0.25f * drum
                else -> 0.25f + 0.25f * sin(t * 3.7f + b * 2.1f) + 0.4f * between
            }.coerceIn(0f, 1f)
        }
        into.bass = drum
        into.treble = (0.3f + 0.6f * between).coerceIn(0f, 1f)
        into.beat = exp(-since * 9f)
        into.hue = fraction(HUE_STEP * count)
        for (k in 0 until SHELLS) {
            val known = k < SHELLS - 1
            into.shellAge[k] = if (known) since + period * k else -1f
            into.shellHue[k] = fraction(HUE_STEP * (count - k))
        }
    }

    private fun fraction(v: Float): Float = v - floor(v)
}
