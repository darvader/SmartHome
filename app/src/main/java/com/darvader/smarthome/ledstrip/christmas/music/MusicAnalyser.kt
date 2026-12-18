package com.darvader.smarthome.ledstrip.christmas.music

import com.darvader.smarthome.ledstrip.FFT
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Turns microphone samples into what the tree's music effects need: how loud each of sixteen
 * pitch ranges is right now (0..1, from bass to treble) and when a beat falls.
 *
 * Levels are relative to the loudest the music has been lately, so the tree reacts the same to
 * quiet and to loud music, and stays dark in a silent room.
 */
class MusicAnalyser(sampleRate: Int) {

    companion object {
        const val BANDS = 16
        /** Samples looked at for one analysis; half of them are new each time. */
        const val WINDOW = 2048
        const val HOP = WINDOW / 2

        private const val LOWEST_HZ = 50.0
        private const val HIGHEST_HZ = 10_000.0
        /** A band this far below its recent peak shows as 0. */
        private const val RANGE_DB = 24f
        /** Peaks below this (relative to full scale) are treated as this loud: silence stays dark. */
        private const val QUIETEST_PEAK_DB = -48f
        /** No band is measured against a peak further than this below the loudest band's. */
        private const val SPREAD_DB = 15f
        /** The lowest part of the range shows as 0, so sound at the edge of hearing does not flicker. */
        private const val DEAD_BAND = 0.06f
        private const val PEAK_FALL_DB_PER_SECOND = 2f
        private const val SHORTEST_BEAT_GAP_SECONDS = 0.22f
        private val HEADER = "music=".toByteArray(Charsets.US_ASCII)
    }

    /** Loudness of each pitch range after the last [add], 0..1, lowest pitch first. */
    val bands = FloatArray(BANDS)
    var bass = 0f
        private set
    var mid = 0f
        private set
    var treble = 0f
        private set
    var level = 0f
        private set
    /** Beats heard so far. */
    var beatCount = 0
        private set

    /** Seconds of sound one [add] covers. */
    val hopSeconds = HOP.toFloat() / sampleRate

    private val fft = FFT(WINDOW)
    private val window = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2 * Math.PI * it / (WINDOW - 1)) }
    private val recent = ShortArray(WINDOW)
    private val re = DoubleArray(WINDOW)
    private val im = DoubleArray(WINDOW)
    /** Band b covers the FFT bins edges[b] until edges[b + 1]. */
    private val edges = IntArray(BANDS + 1)
    private val db = FloatArray(BANDS)
    private val peakDb = FloatArray(BANDS) { QUIETEST_PEAK_DB }
    private val previous = FloatArray(BANDS)
    private val onsets = FloatArray((1f / hopSeconds).roundToInt().coerceAtLeast(8))
    private var onsetAt = 0
    private var sinceBeat = 1f

    init {
        val binHz = sampleRate.toDouble() / WINDOW
        for (i in 0..BANDS) {
            val hz = LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(i.toDouble() / BANDS)
            val bin = (hz / binHz).roundToInt().coerceIn(1, WINDOW / 2 - 1)
            edges[i] = if (i == 0) bin else max(bin, edges[i - 1] + 1)
        }
    }

    /** Takes the next [HOP] samples. Returns true when a beat falls in them. */
    fun add(samples: ShortArray): Boolean {
        System.arraycopy(recent, HOP, recent, 0, WINDOW - HOP)
        System.arraycopy(samples, 0, recent, WINDOW - HOP, HOP)
        for (i in 0 until WINDOW) {
            re[i] = recent[i] / 32768.0 * window[i]
            im[i] = 0.0
        }
        fft.fft(re, im)

        var loudestPeak = QUIETEST_PEAK_DB
        for (b in 0 until BANDS) {
            var power = 0.0
            for (bin in edges[b] until edges[b + 1]) power += re[bin] * re[bin] + im[bin] * im[bin]
            // A full-scale tone comes out at about 0 dB.
            db[b] = (20.0 * log10(sqrt(power) * 4.0 / WINDOW + 1e-9)).toFloat()
            peakDb[b] = max(db[b], max(peakDb[b] - PEAK_FALL_DB_PER_SECOND * hopSeconds, QUIETEST_PEAK_DB))
            if (peakDb[b] > loudestPeak) loudestPeak = peakDb[b]
        }

        var onset = 0f
        var sum = 0f
        for (b in 0 until BANDS) {
            val reference = max(peakDb[b], loudestPeak - SPREAD_DB)
            val raw = (db[b] - reference) / RANGE_DB + 1f
            val value = ((raw - DEAD_BAND) / (1f - DEAD_BAND)).coerceIn(0f, 1f)
            val rise = value - previous[b]
            // A beat is mostly a jump in the bass; the rest of the spectrum counts a little.
            if (rise > 0f) onset += rise * (if (b < 4) 1f else if (b < 6) 0.5f else 0.12f)
            previous[b] = value
            bands[b] = value
            sum += value
        }
        bass = bands.maxOf(0, 4)
        mid = bands.maxOf(4, 11)
        treble = bands.maxOf(11, BANDS)
        level = sum / BANDS

        // A beat stands clearly above what the last second was like.
        val usual = onsets.average().toFloat()
        sinceBeat += hopSeconds
        val beat = onset > 1.5f * usual + 0.18f && sinceBeat >= SHORTEST_BEAT_GAP_SECONDS
        onsets[onsetAt] = onset
        onsetAt = (onsetAt + 1) % onsets.size
        if (beat) {
            beatCount++
            sinceBeat = 0f
        }
        return beat
    }

    /** The packet for the tree: "music=", the beat counter, bass, mids, treble, loudness, the bands. */
    fun packet(): ByteArray {
        val packet = ByteArray(HEADER.size + 5 + BANDS)
        HEADER.copyInto(packet)
        var at = HEADER.size
        packet[at++] = beatCount.toByte()
        packet[at++] = byteOf(bass)
        packet[at++] = byteOf(mid)
        packet[at++] = byteOf(treble)
        packet[at++] = byteOf(level)
        for (b in 0 until BANDS) packet[at++] = byteOf(bands[b])
        return packet
    }

    private fun byteOf(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f).roundToInt().toByte()

    private fun FloatArray.maxOf(from: Int, until: Int): Float {
        var m = 0f
        for (i in from until until) if (this[i] > m) m = this[i]
        return m
    }
}
