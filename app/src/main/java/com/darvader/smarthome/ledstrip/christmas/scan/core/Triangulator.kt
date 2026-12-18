package com.darvader.smarthome.ledstrip.christmas.scan.core

import kotlin.math.acos
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Sight lines towards one LED: where the camera was and in which direction the LED appeared.
 * With a [capacity] the bundle thins itself out when full (every second line goes, and from then
 * on only every second new one is taken), so a long scan cannot fill the memory.
 */
class RayBundle(private val capacity: Int = Int.MAX_VALUE) {
    private var stride = 1
    private var offered = 0

    var size = 0
        private set
    var o = DoubleArray(6 * 3)
        private set
    var d = DoubleArray(6 * 3)
        private set
    var track = IntArray(6)
        private set
    var strength = IntArray(6)
        private set

    fun add(origin: DoubleArray, direction: DoubleArray, trackId: Int, matched: Int) {
        if (offered++ % stride != 0) return
        if (size >= capacity) {
            val kept = (size + 1) / 2
            for (i in 0 until kept) {
                for (a in 0 until 3) {
                    o[i * 3 + a] = o[i * 6 + a]
                    d[i * 3 + a] = d[i * 6 + a]
                }
                track[i] = track[i * 2]
                strength[i] = strength[i * 2]
            }
            size = kept
            stride *= 2
        }
        if (size == track.size) {
            val n = size * 2
            o = o.copyOf(n * 3)
            d = d.copyOf(n * 3)
            track = track.copyOf(n)
            strength = strength.copyOf(n)
        }
        for (a in 0 until 3) {
            o[size * 3 + a] = origin[a]
            d[size * 3 + a] = direction[a]
        }
        track[size] = trackId
        strength[size] = matched
        size++
    }

    /** An independent bundle with the same lines and no capacity. */
    fun copy(): RayBundle {
        val c = RayBundle()
        c.o = o.copyOf()
        c.d = d.copyOf()
        c.track = track.copyOf()
        c.strength = strength.copyOf()
        c.size = size
        return c
    }

    fun addAll(other: RayBundle) {
        val origin = DoubleArray(3)
        val direction = DoubleArray(3)
        for (i in 0 until other.size) {
            for (a in 0 until 3) {
                origin[a] = other.o[i * 3 + a]
                direction[a] = other.d[i * 3 + a]
            }
            add(origin, direction, other.track[i], other.strength[i])
        }
    }
}

class LedSolution(
    val x: Double, val y: Double, val z: Double,
    /** Sight lines that agree with the position. */
    val rays: Int,
    val tracks: Int,
    /** Largest angle between two agreeing sight lines. */
    val baselineDeg: Double,
    /** RMS angle by which the agreeing sight lines miss the position. */
    val rmsDeg: Double,
    /** Total sight lines, agreeing or not. */
    val total: Int,
    /** Seen on one track only, and that for less than a full second cycle: needs a second opinion. */
    val weak: Boolean,
)

/**
 * Finds the point where most sight lines of an LED meet: candidate points from pairs of lines,
 * the one most lines agree with wins and is refined by least squares on the agreeing lines.
 */
class Triangulator {
    var inlierDeg = 0.5
    var minRays = 6
    var minBaselineDeg = 6.0
    var maxRmsDeg = 0.35
    /** A single track is trusted alone only when this many data slots matched its codeword. */
    var soloStrength = 20
    var hypotheses = 80

    /** Why the last [solve] gave no position; for diagnosis. */
    var lastReject = ""
        private set

    private var inlier = BooleanArray(64)

    fun solve(b: RayBundle): LedSolution? {
        val first = solve(b, inlierDeg)
        // Sight lines that agree only loosely are often two groups, taken minutes apart while the
        // phone's sense of position drifted: look for the tighter group.
        return if (first == null && lastReject == "rms") solve(b, inlierDeg / 2) else first
    }

    private fun solve(b: RayBundle, inlierDeg: Double): LedSolution? {
        val n = b.size
        lastReject = "few rays"
        if (n < minRays) return null
        if (inlier.size < n) inlier = BooleanArray(n * 2)
        val tan2 = tan(Math.toRadians(inlierDeg)).let { it * it }
        val step = maxOf(1, n / 300)
        var seed = 12345L + n
        var best: DoubleArray? = null
        var bestScore = -1
        val p = DoubleArray(3)
        val cosMin = Math.cos(Math.toRadians(1.5))
        for (h in 0 until hypotheses) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val i = ((seed ushr 33) % n).toInt()
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val j = ((seed ushr 33) % n).toInt()
            if (i == j) continue
            if (!closest(b, i, j, cosMin, p)) continue
            var score = 0
            var q = 0
            while (q < n) {
                if (error2(b, q, p) <= tan2) score++
                q += step
            }
            if (score > bestScore) {
                bestScore = score
                best = p.copyOf()
            }
        }
        lastReject = "no crossing"
        val x = best ?: return null
        lastReject = "few agree"
        var count = 0
        for (round in 0 until 4) {
            count = 0
            for (q in 0 until n) {
                inlier[q] = error2(b, q, x) <= tan2
                if (inlier[q]) count++
            }
            if (count < minRays || !leastSquares(b, n, x)) return null
        }
        // Statistics over the agreeing lines.
        var sum = 0.0
        var first = -1
        var tracks = 0
        var strongest = 0
        val seen = HashSet<Int>()
        count = 0
        for (q in 0 until n) {
            val e = error2(b, q, x)
            inlier[q] = e <= tan2
            if (!inlier[q]) continue
            count++
            sum += e
            if (first < 0) first = q
            if (seen.add(b.track[q])) tracks++
            if (b.strength[q] > strongest) strongest = b.strength[q]
        }
        if (count < minRays) return null
        val far = farthest(b, n, first)
        val baseline = Math.toDegrees(angle(b, far, farthest(b, n, far)))
        val rms = Math.toDegrees(sqrt(sum / count))
        lastReject = "baseline"
        if (baseline < minBaselineDeg) return null
        lastReject = "rms"
        if (rms > maxRmsDeg) return null
        lastReject = ""
        return LedSolution(x[0], x[1], x[2], count, tracks, baseline, rms, n, tracks < 2 && strongest < soloStrength)
    }

    /** Middle of the shortest connection between lines [i] and [j]; false when they are too parallel. */
    private fun closest(b: RayBundle, i: Int, j: Int, cosMin: Double, out: DoubleArray): Boolean {
        val o = b.o
        val d = b.d
        val i3 = i * 3
        val j3 = j * 3
        val dot = d[i3] * d[j3] + d[i3 + 1] * d[j3 + 1] + d[i3 + 2] * d[j3 + 2]
        if (dot > cosMin) return false
        val wx = o[i3] - o[j3]
        val wy = o[i3 + 1] - o[j3 + 1]
        val wz = o[i3 + 2] - o[j3 + 2]
        val dw = d[i3] * wx + d[i3 + 1] * wy + d[i3 + 2] * wz
        val ew = d[j3] * wx + d[j3 + 1] * wy + d[j3 + 2] * wz
        val den = 1.0 - dot * dot
        val s = (dot * ew - dw) / den
        val t = (ew - dot * dw) / den
        if (s < 0.1 || t < 0.1) return false
        for (a in 0 until 3) out[a] = 0.5 * (o[i3 + a] + s * d[i3 + a] + o[j3 + a] + t * d[j3 + a])
        return true
    }

    /** Squared tangent of the angle between line [q] and the direction to [x]; huge when behind. */
    private fun error2(b: RayBundle, q: Int, x: DoubleArray): Double {
        val q3 = q * 3
        val px = x[0] - b.o[q3]
        val py = x[1] - b.o[q3 + 1]
        val pz = x[2] - b.o[q3 + 2]
        val along = px * b.d[q3] + py * b.d[q3 + 1] + pz * b.d[q3 + 2]
        if (along <= 0.05) return Double.MAX_VALUE
        val perp2 = px * px + py * py + pz * pz - along * along
        return perp2 / (along * along)
    }

    /** Point with the least squared distance to the agreeing lines. */
    private fun leastSquares(b: RayBundle, n: Int, x: DoubleArray): Boolean {
        var a00 = 0.0; var a01 = 0.0; var a02 = 0.0; var a11 = 0.0; var a12 = 0.0; var a22 = 0.0
        var r0 = 0.0; var r1 = 0.0; var r2 = 0.0
        for (q in 0 until n) {
            if (!inlier[q]) continue
            val q3 = q * 3
            val dx = b.d[q3]; val dy = b.d[q3 + 1]; val dz = b.d[q3 + 2]
            val ox = b.o[q3]; val oy = b.o[q3 + 1]; val oz = b.o[q3 + 2]
            val m00 = 1 - dx * dx; val m01 = -dx * dy; val m02 = -dx * dz
            val m11 = 1 - dy * dy; val m12 = -dy * dz; val m22 = 1 - dz * dz
            a00 += m00; a01 += m01; a02 += m02; a11 += m11; a12 += m12; a22 += m22
            r0 += m00 * ox + m01 * oy + m02 * oz
            r1 += m01 * ox + m11 * oy + m12 * oz
            r2 += m02 * ox + m12 * oy + m22 * oz
        }
        val c00 = a11 * a22 - a12 * a12
        val c01 = a02 * a12 - a01 * a22
        val c02 = a01 * a12 - a02 * a11
        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (Math.abs(det) < 1e-9) return false
        val c11 = a00 * a22 - a02 * a02
        val c12 = a01 * a02 - a00 * a12
        val c22 = a00 * a11 - a01 * a01
        x[0] = (c00 * r0 + c01 * r1 + c02 * r2) / det
        x[1] = (c01 * r0 + c11 * r1 + c12 * r2) / det
        x[2] = (c02 * r0 + c12 * r1 + c22 * r2) / det
        return true
    }

    private fun angle(b: RayBundle, i: Int, j: Int): Double {
        val dot = b.d[i * 3] * b.d[j * 3] + b.d[i * 3 + 1] * b.d[j * 3 + 1] + b.d[i * 3 + 2] * b.d[j * 3 + 2]
        return acos(dot.coerceIn(-1.0, 1.0))
    }

    private fun farthest(b: RayBundle, n: Int, from: Int): Int {
        var best = from
        var bestAngle = -1.0
        for (q in 0 until n) {
            if (!inlier[q]) continue
            val a = angle(b, from, q)
            if (a > bestAngle) {
                bestAngle = a
                best = q
            }
        }
        return best
    }
}
