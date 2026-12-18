package com.darvader.smarthome.ledstrip.christmas.scan.core

import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Slot clock of the beacon, in camera time.
 *
 * Once per cycle every LED is green at the same moment. The middle of each green slot is measured
 * from the times of the green blobs, and a straight line through those middles gives the phase and
 * the (slightly different) rate of the controller's clock. Only camera timestamps are used.
 */
class BeaconClock(slotMs: Int) {
    val nominalSlotNs: Double = slotMs * 1e6
    private val nominalCycleNs = nominalSlotNs * BeaconCode.SLOTS

    private var baseNs = 0L
    private var hasBase = false
    private var started = false
    private var sum = DoubleArray(64)
    private var count = IntArray(64)
    private var cycles = 0
    private var lastGreenNs = 0.0
    private var dirty = false

    /** Middle of the green slot of cycle 0, relative to [baseNs]. */
    private var centre0 = 0.0
    private var cycleNs = nominalCycleNs

    /** True once at least one complete green slot has been seen. */
    @Volatile
    var locked = false
        private set

    /** Number of green slots the clock is based on. */
    @Volatile
    var cyclesUsed = 0
        private set

    /** Measured cycle length divided by the nominal one. */
    val rate: Double get() = cycleNs / nominalCycleNs

    fun add(frame: FrameObs) {
        if (!hasBase) {
            baseNs = frame.tNs
            hasBase = true
        }
        val now = (frame.tNs - baseNs).toDouble()
        // Lights that are steady white (already located) or colourless do not count either way.
        var greens = 0
        var coloured = 0
        for (b in frame.blobs) {
            if (b.cls == Cls.GREEN) greens++
            if (b.cls != Cls.AMBIGUOUS) coloured++
        }
        if (greens >= MIN_GREEN && greens * 2 >= coloured) {
            for (b in frame.blobs) {
                if (b.cls != Cls.GREEN) continue
                val t = (frame.timeOfRow(b.v) - baseNs).toDouble()
                if (!started) {
                    centre0 = t
                    started = true
                }
                val k = ((t - centre0) / cycleNs).roundToLong()
                if (k < 0 || k >= MAX_CYCLES) continue
                // Once the rhythm is known, green outside the green slot is something else.
                if (cyclesUsed >= 3 && Math.abs(t - (centre0 + k * cycleNs)) > nominalSlotNs) continue
                val index = k.toInt()
                if (index >= sum.size) {
                    val size = maxOf(sum.size * 2, index + 1)
                    sum = sum.copyOf(size)
                    count = count.copyOf(size)
                }
                sum[index] += t
                count[index]++
                if (index + 1 > cycles) cycles = index + 1
                if (t > lastGreenNs) lastGreenNs = t
            }
            dirty = true
        }
        // Fit only between green slots, so that a half-collected slot does not pull the line.
        if (dirty && now - lastGreenNs > nominalSlotNs) {
            fit()
            dirty = false
        }
    }

    private fun fit() {
        var maxCount = 0
        for (k in 0 until cycles) if (count[k] > maxCount) maxCount = count[k]
        val need = maxOf(MIN_GREEN, maxCount / 5)
        var n = 0
        var kMin = Int.MAX_VALUE
        var kMax = -1
        var sw = 0.0
        var sk = 0.0
        var sm = 0.0
        var skk = 0.0
        var skm = 0.0
        for (k in 0 until cycles) {
            if (count[k] < need) continue
            val w = count[k].toDouble()
            val m = sum[k] / count[k]
            n++
            if (k < kMin) kMin = k
            kMax = k
            sw += w
            sk += w * k
            sm += w * m
            skk += w * k * k
            skm += w * k * m
        }
        if (n == 0) return
        var slope = nominalCycleNs
        if (n >= 6 && kMax - kMin >= 8) {
            val den = sw * skk - sk * sk
            if (den > 0.0) {
                slope = (sw * skm - sk * sm) / den
                slope = slope.coerceIn(nominalCycleNs * (1 - MAX_RATE_ERROR), nominalCycleNs * (1 + MAX_RATE_ERROR))
            }
        }
        centre0 = (sm - slope * sk) / sw
        cycleNs = slope
        cyclesUsed = n
        locked = true
    }

    /**
     * Slot coordinate of camera time [tNs]: the integer part is the slot number counted from the
     * first green slot (slot number modulo 16 is the position in the cycle, 0 = green), the
     * fraction is the position inside the slot.
     */
    fun slot(tNs: Long): Double = ((tNs - baseNs) - centre0) / (cycleNs / BeaconCode.SLOTS) + 0.5

    /** Seconds between the last green slot the clock used and camera time [tNs]. */
    fun secondsSinceGreen(tNs: Long): Double = ((tNs - baseNs) - lastGreenNs) / 1e9

    /** Slot number when the whole interval [fromNs, toNs] lies inside one slot, otherwise [NO_SLOT]. */
    fun cleanSlot(fromNs: Long, toNs: Long): Long {
        val a = floor(slot(fromNs))
        val b = floor(slot(toNs))
        return if (a == b) a.toLong() else NO_SLOT
    }

    companion object {
        const val NO_SLOT = Long.MIN_VALUE
        private const val MIN_GREEN = 3
        private const val MAX_CYCLES = 100_000L
        private const val MAX_RATE_ERROR = 3e-4
    }
}
