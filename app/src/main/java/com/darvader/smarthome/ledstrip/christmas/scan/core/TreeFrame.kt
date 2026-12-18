package com.darvader.smarthome.ledstrip.christmas.scan.core

import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The finished map: every LED in tree coordinates (metres): origin on the trunk axis at the
 * bottom of the tree, +y up, +z towards where the scan started ("front"), +x to the right
 * when looking at the tree from the front.
 */
class TreeModel(
    val count: Int,
    /** x, y, z per LED. */
    val xyz: FloatArray,
    /** False where an LED was not seen and its position is filled in from its neighbours. */
    val measured: BooleanArray,
    val heightM: Float,
    /** LEDs whose measured position did not fit their neighbours on the strip and was dropped. */
    val rejected: Int,
) {
    val measuredCount: Int get() = measured.count { it }

    /**
     * The table as the controller stores it (see TreeMap.cpp in the firmware): "TRE1", count,
     * height in mm, CRC-32 of the payload, then x, y, z as int16 millimetres, all little endian.
     */
    fun toBlob(): ByteArray {
        val payload = ByteArray(count * 6)
        for (i in 0 until count * 3) {
            val mm = (xyz[i] * 1000f).roundToInt().coerceIn(-32768, 32767)
            payload[i * 2] = mm.toByte()
            payload[i * 2 + 1] = (mm shr 8).toByte()
        }
        val crc = CRC32().apply { update(payload) }.value
        val heightMm = (heightM * 1000f).roundToInt().coerceIn(1, 65535)
        val blob = ByteArray(HEADER + payload.size)
        blob[0] = 'T'.code.toByte()
        blob[1] = 'R'.code.toByte()
        blob[2] = 'E'.code.toByte()
        blob[3] = '1'.code.toByte()
        blob[4] = count.toByte()
        blob[5] = (count shr 8).toByte()
        blob[6] = heightMm.toByte()
        blob[7] = (heightMm shr 8).toByte()
        for (k in 0 until 4) blob[8 + k] = (crc shr (8 * k)).toByte()
        payload.copyInto(blob, HEADER)
        return blob
    }

    companion object {
        const val HEADER = 12

        /** Reads a table made by [toBlob]; null when it is not one. [measured] defaults to all. */
        fun fromBlob(blob: ByteArray, measured: BooleanArray? = null): TreeModel? {
            if (blob.size < HEADER || blob[0] != 'T'.code.toByte() || blob[1] != 'R'.code.toByte() ||
                blob[2] != 'E'.code.toByte() || blob[3] != '1'.code.toByte()
            ) return null
            val count = (blob[4].toInt() and 0xFF) or ((blob[5].toInt() and 0xFF) shl 8)
            val heightMm = (blob[6].toInt() and 0xFF) or ((blob[7].toInt() and 0xFF) shl 8)
            if (count == 0 || blob.size != HEADER + count * 6) return null
            val xyz = FloatArray(count * 3)
            for (i in 0 until count * 3) {
                val o = HEADER + i * 2
                xyz[i] = ((blob[o].toInt() and 0xFF) or (blob[o + 1].toInt() shl 8)) / 1000f
            }
            val flags = if (measured != null && measured.size == count) measured else BooleanArray(count) { true }
            return TreeModel(count, xyz, flags, heightMm / 1000f, 0)
        }

        /** CRC field of a blob made by [toBlob], as the controller prints it. */
        fun crcHex(blob: ByteArray): String {
            var crc = 0L
            for (k in 0 until 4) crc = crc or ((blob[8 + k].toLong() and 0xFF) shl (8 * k))
            return String.format("%08x", crc)
        }
    }
}

/** Turns solved positions in scan coordinates into a [TreeModel]. */
object TreeFrame {
    /** How many strip positions away a neighbour may be to vouch for an LED. */
    private const val REACH = 3
    /** Neighbours on the strip cannot be further apart than the wire between them, with slack. */
    private const val SLACK = 1.4
    private const val PITCH_QUANTILE = 0.75
    private const val SLACK_M = 0.04
    private const val BOTTOM_QUANTILE = 0.03

    /**
     * [leds] are the solved positions in scan coordinates (y up). [front] is where the camera
     * was when the scan started. Returns null when too few LEDs are solved to define the tree.
     */
    fun build(leds: Array<LedSolution?>, front: DoubleArray): TreeModel? {
        val n = leds.size
        val p = Array(n) { i -> leds[i]?.let { doubleArrayOf(it.x, it.y, it.z) } }
        val weak = BooleanArray(n) { leds[it]?.weak == true }

        // Length of the wire between two LEDs: neighbours are at most that far apart, and many of
        // them nearly so, so it is taken from the upper end of the measured distances.
        val steps = ArrayList<Double>()
        for (i in 0 until n - 1) {
            val a = p[i]
            val b = p[i + 1]
            if (a != null && b != null && !weak[i] && !weak[i + 1]) steps.add(Vec.distance(a, b))
        }
        if (steps.size < 8) return null
        steps.sort()
        val spacing = steps[((steps.size - 1) * PITCH_QUANTILE).toInt()]

        // Drop positions that their neighbours on the strip contradict: further away from most
        // of them than the wire allows. One on a single short sighting needs a neighbour's support.
        var rejected = 0
        repeat(2) {
            val bad = ArrayList<Int>()
            for (i in 0 until n) {
                val pi = p[i] ?: continue
                var agree = 0
                var contradict = 0
                for (j in maxOf(0, i - REACH)..minOf(n - 1, i + REACH)) {
                    val pj = p[j]
                    if (j == i || pj == null || weak[j]) continue
                    if (Vec.distance(pi, pj) <= spacing * SLACK * abs(i - j) + SLACK_M) agree++ else contradict++
                }
                if (contradict > agree || (weak[i] && agree == 0)) bad.add(i)
            }
            for (i in bad) p[i] = null
            rejected += bad.size
        }
        val kept = (0 until n).filter { p[it] != null }
        if (kept.size < 8) return null

        // Bottom and top of the tree. The first LEDs of a strip often hang below the tree on the
        // way to the controller, so the bottom is where the bulk of the LEDs starts; LEDs below
        // it simply get a negative height.
        val heights = kept.map { p[it]!![1] }.sorted()
        val yMin = heights[((heights.size - 1) * BOTTOM_QUANTILE).toInt()]
        val yMax = heights[heights.size - 1]
        val height = maxOf(yMax - yMin, 0.01)

        // Trunk axis: vertical line that the LEDs lie around like a cone.
        val axis = fitAxis(kept.map { p[it]!! }, yMin)

        // Front direction, horizontal, from the axis towards where the scan started.
        var fx = front[0] - axis[0]
        var fz = front[2] - axis[1]
        val fn = sqrt(fx * fx + fz * fz)
        if (fn > 1e-6) {
            fx /= fn
            fz /= fn
        } else {
            fx = 0.0
            fz = 1.0
        }

        val xyz = FloatArray(n * 3)
        val measured = BooleanArray(n)
        val radius = DoubleArray(n)
        val angle = DoubleArray(n)
        val up = DoubleArray(n)
        for (i in kept) {
            val dx = p[i]!![0] - axis[0]
            val dz = p[i]!![2] - axis[1]
            val x = dx * fz - dz * fx
            val z = dx * fx + dz * fz
            measured[i] = true
            radius[i] = sqrt(x * x + z * z)
            angle[i] = atan2(x, z)
            up[i] = p[i]!![1] - yMin
        }

        // How fast the strip winds around the trunk, to fill gaps longer than half a turn right.
        val turns = ArrayList<Double>()
        for (i in 0 until n - 1) if (measured[i] && measured[i + 1]) turns.add(wrap(angle[i + 1] - angle[i]))
        turns.sort()
        val winding = if (turns.isEmpty()) 0.0 else turns[turns.size / 2]

        var before = -1
        var i = 0
        while (i < n) {
            if (measured[i]) {
                before = i
                i++
                continue
            }
            var after = i
            while (after < n && !measured[after]) after++
            for (k in i until after) {
                if (before < 0 && after >= n) break
                if (before < 0 || after >= n) {
                    val source = if (before < 0) after else before
                    radius[k] = radius[source]
                    angle[k] = angle[source] + winding * (k - source)
                    up[k] = up[source]
                } else {
                    val t = (k - before).toDouble() / (after - before)
                    var turn = wrap(angle[after] - angle[before])
                    val expected = winding * (after - before)
                    turn += 2 * Math.PI * ((expected - turn) / (2 * Math.PI)).roundToLong()
                    radius[k] = radius[before] + t * (radius[after] - radius[before])
                    angle[k] = angle[before] + t * turn
                    up[k] = up[before] + t * (up[after] - up[before])
                }
            }
            i = after
        }
        for (k in 0 until n) {
            xyz[k * 3] = (radius[k] * sin(angle[k])).toFloat()
            xyz[k * 3 + 1] = up[k].toFloat()
            xyz[k * 3 + 2] = (radius[k] * cos(angle[k])).toFloat()
        }
        return TreeModel(n, xyz, measured, height.toFloat(), rejected)
    }

    private fun wrap(a: Double): Double {
        var x = a
        while (x > Math.PI) x -= 2 * Math.PI
        while (x <= -Math.PI) x += 2 * Math.PI
        return x
    }

    /**
     * Horizontal position (x, z) of the vertical axis of the cone that fits the points best: the
     * distance from the axis is modelled as b - a * height. Falls back to the centroid.
     */
    private fun fitAxis(points: List<DoubleArray>, yMin: Double): DoubleArray {
        var cx = 0.0
        var cz = 0.0
        for (q in points) {
            cx += q[0]
            cz += q[2]
        }
        cx /= points.size
        cz /= points.size
        val centroid = doubleArrayOf(cx, cz)
        var a = 0.0
        var b = 0.0
        for (iteration in 0 until 15) {
            val m = Array(4) { DoubleArray(5) }
            for (q in points) {
                val dx = q[0] - cx
                val dz = q[2] - cz
                val rho = maxOf(sqrt(dx * dx + dz * dz), 1e-6)
                val h = q[1] - yMin
                // residual = rho - (b - a h); derivatives for cx, cz, a, b
                val j = doubleArrayOf(-dx / rho, -dz / rho, h, -1.0)
                val r = rho - (b - a * h)
                for (row in 0 until 4) {
                    for (col in 0 until 4) m[row][col] += j[row] * j[col]
                    m[row][4] -= j[row] * r
                }
            }
            val step = solve4(m) ?: return centroid
            cx += step[0]
            cz += step[1]
            a += step[2]
            b += step[3]
            if (cx.isNaN() || cz.isNaN()) return centroid
        }
        val moved = sqrt((cx - centroid[0]) * (cx - centroid[0]) + (cz - centroid[1]) * (cz - centroid[1]))
        return if (moved > 1.0) centroid else doubleArrayOf(cx, cz)
    }

    /** Gaussian elimination of a 4 x 5 augmented matrix; null when singular. */
    private fun solve4(m: Array<DoubleArray>): DoubleArray? {
        for (col in 0 until 4) {
            var pivot = col
            for (row in col + 1 until 4) if (abs(m[row][col]) > abs(m[pivot][col])) pivot = row
            if (abs(m[pivot][col]) < 1e-12) return null
            val t = m[col]
            m[col] = m[pivot]
            m[pivot] = t
            for (row in 0 until 4) {
                if (row == col) continue
                val f = m[row][col] / m[col][col]
                for (k in col until 5) m[row][k] -= f * m[col][k]
            }
        }
        return DoubleArray(4) { m[it][4] / m[it][it] }
    }
}
