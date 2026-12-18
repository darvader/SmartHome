package com.darvader.smarthome.ledstrip.christmas.scan.core

/**
 * A stretch of a track that shows one identified LED: samples [from, to), minus the sample ranges
 * in [bad] (pairs of from, to) whose slot contradicted the codeword.
 */
class Segment(val from: Int, val to: Int, val led: Int, /** Data slots that agreed with the codeword. */ val matched: Int, val bad: IntArray) {
    fun contains(sample: Int): Boolean {
        if (sample < from || sample >= to) return false
        var i = 0
        while (i < bad.size) {
            if (sample >= bad[i] && sample < bad[i + 1]) return false
            i += 2
        }
        return true
    }
}

/**
 * Reads the red/blue sequence of a track against the beacon clock.
 *
 * Every slot of the track gets one symbol from the samples whose exposure lies safely inside the
 * slot. A stretch is identified when its symbols fit exactly one LED and cover at least [minKnown]
 * of the 15 code positions; from then on single contradicting slots are tolerated, two within one
 * cycle end the stretch. Not thread safe.
 */
class TrackDecoder(private val code: BeaconCode, private val clock: BeaconClock) {
    var guardNs = 12_000_000L
    var minKnown = 13

    private var slotN = LongArray(64)
    private var slotSym = ByteArray(64)
    private var slotFrom = IntArray(64)
    private var slotTo = IntArray(64)
    private var match = 0

    fun decode(track: Track.Samples, frames: List<FrameObs>): List<Segment> {
        val out = ArrayList<Segment>(1)
        if (!clock.locked || track.size == 0) return out
        val m = buildSlots(track, frames)
        var start = 0
        while (start < m) {
            if (slotSym[start] == UNKNOWN) {
                start++
                continue
            }
            var mask = 0
            var value = 0
            var matched = 0
            var locked = false
            var word = 0
            var led = -1
            var lastBad = -1
            var bad: ArrayList<Int>? = null
            var end = m
            var next = m
            var k = start
            while (k < m) {
                val sym = slotSym[k]
                if (sym == UNKNOWN) {
                    k++
                    continue
                }
                val pos = Math.floorMod(slotN[k], BeaconCode.SLOTS.toLong()).toInt()
                var ok: Boolean
                if (sym == CONFLICT) {
                    ok = false
                } else if (pos == 0) {
                    ok = sym == GREEN
                } else if (sym == GREEN) {
                    ok = false
                } else {
                    val bit = 1 shl (pos - 1)
                    val red = sym == RED
                    if (locked) {
                        ok = ((word and bit) != 0) == red
                    } else if (mask and bit != 0) {
                        ok = ((value and bit) != 0) == red
                    } else {
                        mask = mask or bit
                        if (red) value = value or bit
                        val count = countMatches(mask, value)
                        ok = count > 0
                        if (count == 1 && Integer.bitCount(mask) >= minKnown) {
                            locked = true
                            led = match
                            word = code.words[led]
                        }
                    }
                    if (ok) matched++
                }
                if (ok) {
                    k++
                    continue
                }
                if (!locked) {
                    // Nothing fits from this start: try again one slot later.
                    end = k
                    next = start + 1
                    break
                }
                if (lastBad >= 0 && slotN[k] - slotN[lastBad] < BeaconCode.SLOTS) {
                    end = lastBad
                    next = lastBad
                    bad!!.removeAt(bad.size - 1)
                    bad.removeAt(bad.size - 1)
                    break
                }
                lastBad = k
                if (bad == null) bad = ArrayList(4)
                bad.add(slotFrom[k])
                bad.add(slotTo[k])
                k++
            }
            if (locked && end > start) {
                out.add(Segment(slotFrom[start], slotTo[end - 1], led, matched, bad?.toIntArray() ?: NONE))
                if (next <= start) next = start + 1
            }
            start = next
        }
        return out
    }

    /**
     * Recognises a track that is too short for [decode] among a few [candidates] (the first
     * [count] entries): the LEDs that are expected where the track is. Returns the one candidate
     * whose codeword fits every slot of the track, provided the track shows both colours and at
     * least [minSlots] data slots; null when none or more than one fits.
     */
    fun assist(track: Track.Samples, frames: List<FrameObs>, candidates: IntArray, count: Int, minSlots: Int): Segment? {
        if (!clock.locked || track.size == 0) return null
        val m = buildSlots(track, frames)
        var reds = 0
        var blues = 0
        for (k in 0 until m) {
            when (slotSym[k]) {
                RED -> reds++
                BLUE -> blues++
                CONFLICT -> return null
            }
        }
        if (reds == 0 || blues == 0 || reds + blues < minSlots) return null
        var best = -1
        for (c in 0 until count) {
            val word = code.words[candidates[c]]
            var fits = true
            for (k in 0 until m) {
                val sym = slotSym[k]
                if (sym == UNKNOWN) continue
                val pos = Math.floorMod(slotN[k], BeaconCode.SLOTS.toLong()).toInt()
                fits = if (pos == 0) sym == GREEN else sym != GREEN && (((word shr (pos - 1)) and 1) == 1) == (sym == RED)
                if (!fits) break
            }
            if (!fits) continue
            if (best >= 0) return null
            best = candidates[c]
        }
        if (best < 0) return null
        return Segment(0, track.size, best, reds + blues, NONE)
    }

    /** Groups the samples into slots and gives each slot its symbol. Returns the number of slots. */
    private fun buildSlots(track: Track.Samples, frames: List<FrameObs>): Int {
        if (slotN.size < track.size) {
            val n = track.size * 2
            slotN = LongArray(n)
            slotSym = ByteArray(n)
            slotFrom = IntArray(n)
            slotTo = IntArray(n)
        }
        var m = 0
        for (i in 0 until track.size) {
            val f = frames[track.frame[i]]
            val mid = f.timeOfRow(track.v[i])
            val n = Math.floor(clock.slot(mid)).toLong()
            if (m == 0 || slotN[m - 1] != n) {
                slotN[m] = n
                slotSym[m] = UNKNOWN
                slotFrom[m] = i
                m++
            }
            slotTo[m - 1] = i + 1
            val c = track.cls[i]
            if (c.toInt() == Cls.AMBIGUOUS) continue
            val half = f.exposureNs / 2 + guardNs
            if (clock.cleanSlot(mid - half, mid + half) != n) continue
            val current = slotSym[m - 1]
            if (current == UNKNOWN) slotSym[m - 1] = c else if (current != c) slotSym[m - 1] = CONFLICT
        }
        return m
    }

    private fun countMatches(mask: Int, value: Int): Int {
        var count = 0
        val words = code.words
        for (i in words.indices) {
            if ((words[i] xor value) and mask == 0) {
                count++
                match = i
            }
        }
        return count
    }

    private companion object {
        val RED = Cls.RED.toByte()
        val BLUE = Cls.BLUE.toByte()
        val GREEN = Cls.GREEN.toByte()
        const val UNKNOWN: Byte = 8
        const val CONFLICT: Byte = 9
        val NONE = IntArray(0)
    }
}
