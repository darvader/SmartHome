package com.darvader.smarthome.ledstrip.christmas

import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * LED positions the way the controller's effects see them: in units of the tree height, y = 0 at
 * the bottom and 1 at the top, x and z measured from the trunk.
 */
class TreeShape(val x: FloatArray, val y: FloatArray, val z: FloatArray, val measured: BooleanArray? = null) {
    val count = x.size
    /** Distance from the trunk, 0..1 of the widest LED. */
    val radius = FloatArray(count)
    /** Direction around the trunk, 0..1. */
    val angle = FloatArray(count)
    var maxRadius = 1e-6f
        private set

    init {
        for (i in 0 until count) {
            radius[i] = sqrt(x[i] * x[i] + z[i] * z[i])
            angle[i] = ((atan2(x[i], z[i]) + Math.PI) / (2 * Math.PI)).toFloat()
            if (radius[i] > maxRadius) maxRadius = radius[i]
        }
        for (i in 0 until count) radius[i] /= maxRadius
    }

    companion object {
        fun fromModel(model: TreeModel): TreeShape {
            val h = maxOf(model.heightM, 0.01f)
            return TreeShape(
                FloatArray(model.count) { model.xyz[it * 3] / h },
                FloatArray(model.count) { maxOf(0f, model.xyz[it * 3 + 1] / h) },
                FloatArray(model.count) { model.xyz[it * 3 + 2] / h },
                model.measured,
            )
        }

        /** A stand-in tree: lights spread evenly over a cone. */
        fun cone(count: Int): TreeShape {
            val x = FloatArray(count)
            val y = FloatArray(count)
            val z = FloatArray(count)
            for (i in 0 until count) {
                val h = (i + 0.5f) / count
                val r = 0.36f * (1f - h) + 0.015f
                val a = i * 2.39996f // golden angle: no two lights line up
                x[i] = r * sin(a)
                y[i] = h
                z[i] = r * cos(a)
            }
            return TreeShape(x, y, z)
        }
    }
}

/**
 * One light effect of the tree: the command that starts it on the controller, how it is called on
 * screen, and a rough re-creation of it for the previews (the controller has the real one).
 */
class TreeEffect(
    val command: String,
    val name: String,
    /** What the Amount slider changes, or null when the effect has nothing to count. */
    val amountLabel: String?,
    /** Amount the controller starts the effect with; 0 = it keeps the last amount. */
    val startAmount: Int,
    /** A moment of the effect that shows it well, for the still pictures on the buttons. */
    val stillTime: Float,
    private val painter: (TreeShape, Float, Int, IntArray) -> Unit,
) {
    /** Fills [out] with the colour of every LED of [shape] at time [t] seconds. */
    fun paint(shape: TreeShape, t: Float, amount: Int, out: IntArray) = painter(shape, t, amount, out)
}

object TreeEffects {
    /** Effects that use the measured positions as a volume. */
    val shapes = listOf(
        TreeEffect("treePlane", "Sweep", "Band width", 2, 3.4f, ::plane),
        TreeEffect("treeGradient", "Layers", "Colour repeats", 1, 0f, ::gradient),
        TreeEffect("treeSpiral", "Candy cane", "Stripes", 2, 0f, ::candyCane),
        TreeEffect("treeSpiralRainbow", "Rainbow spiral", "Rainbows", 1, 0f, ::rainbowSpiral),
        TreeEffect("treeRipple", "Ripples", "Ripples at once", 3, 0.6f, ::ripples),
        TreeEffect("treeBall", "Glow ball", "Ball size", 2, 3.63f, ::ball),
        TreeEffect("treeSnow", "Snow", "Snowfall", 5, 3f, ::snow),
        TreeEffect("treeFire", "Fire", "Flame height", 2, 0f, ::fire),
        TreeEffect("treeFireworks", "Fireworks", null, 1, 1.7f, ::fireworks),
    )

    /** The older rainbows, wheels and beams. */
    val rainbows = listOf(
        TreeEffect("christmasHorizontal", "Rainbow rising", "Colour repeats", 0, 0f) { s, t, n, o -> rainbowAlong(s, t, n, o, 1) },
        TreeEffect("christmasZ", "Rainbow across", "Colour repeats", 0, 0f) { s, t, n, o -> rainbowAlong(s, t, n, o, 0) },
        TreeEffect("christmasVertical", "Rainbow in depth", "Colour repeats", 0, 0f) { s, t, n, o -> rainbowAlong(s, t, n, o, 2) },
        TreeEffect("christmasSevenH", "Three bands", null, 0, 0f, ::threeBands),
        TreeEffect("christmasRotationY", "Wheel, from above", "Colour repeats", 0, 0f) { s, t, n, o -> wheel(s, t, n, o, 2, 0) },
        TreeEffect("christmasRotationZ", "Wheel, from the front", "Colour repeats", 0, 0f) { s, t, n, o -> wheel(s, t, n, o, 1, 0) },
        TreeEffect("christmasRotationX", "Wheel, from the side", "Colour repeats", 0, 0f) { s, t, n, o -> wheel(s, t, n, o, 2, 1) },
        TreeEffect("christmasSmoothRotationY", "Beam, from above", "Colour repeats", 0, 0f) { s, t, n, o -> beam(s, t, n, o, 2, 0) },
        TreeEffect("christmasSmoothRotationZ", "Beam, from the front", "Colour repeats", 0, 1.5f) { s, t, n, o -> beam(s, t, n, o, 1, 0) },
        TreeEffect("christmasSmoothRotationX", "Beam, from the side", "Colour repeats", 0, 0f) { s, t, n, o -> beam(s, t, n, o, 2, 1) },
    )

    val all = shapes + rainbows

    fun byCommand(command: String?): TreeEffect? = all.firstOrNull { it.command == command }

    // ---------- helpers ----------

    private fun rgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun fract(v: Float): Float = v - floor(v)
    private fun smooth(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
    private fun gauss(d: Float, width: Float): Float = exp(-(d * d) / (2f * width * width))

    /** A fully saturated colour: hue 0..1 (wraps), brightness 0..1. */
    private fun hue(h: Float, value: Float): Int {
        val p = fract(h) * 6f
        val k = p.toInt()
        val f = p - k
        val v = value.coerceIn(0f, 1f)
        return when (k) {
            0 -> rgb(v, v * f, 0f)
            1 -> rgb(v * (1f - f), v, 0f)
            2 -> rgb(0f, v, v * f)
            3 -> rgb(0f, v * (1f - f), v)
            4 -> rgb(v * f, 0f, v)
            else -> rgb(v, 0f, v * (1f - f))
        }
    }

    private fun hash(a: Int, b: Int, c: Int): Float {
        var h = a * 374761393 + b * 668265263 + c * 2147483647
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }

    private fun noise(x: Float, y: Float, z: Float): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val zi = floor(z).toInt()
        val fx = smooth(x - xi)
        val fy = smooth(y - yi)
        val fz = smooth(z - zi)
        fun mix(a: Float, b: Float, f: Float) = a + (b - a) * f
        val c00 = mix(hash(xi, yi, zi), hash(xi + 1, yi, zi), fx)
        val c10 = mix(hash(xi, yi + 1, zi), hash(xi + 1, yi + 1, zi), fx)
        val c01 = mix(hash(xi, yi, zi + 1), hash(xi + 1, yi, zi + 1), fx)
        val c11 = mix(hash(xi, yi + 1, zi + 1), hash(xi + 1, yi + 1, zi + 1), fx)
        return mix(mix(c00, c10, fy), mix(c01, c11, fy), fz)
    }

    private fun distance(s: TreeShape, i: Int, x: Float, y: Float, z: Float): Float {
        val dx = s.x[i] - x
        val dy = s.y[i] - y
        val dz = s.z[i] - z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    // ---------- shapes in space ----------

    private fun plane(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val tilt = (0.5f + 0.5f * sin(t * 0.11f)) * (Math.PI.toFloat() / 2f)
        val turn = t * 0.2f
        val nx = sin(tilt) * cos(turn)
        val ny = cos(tilt)
        val nz = sin(tilt) * sin(turn)
        val position = 0.62f * sin(t * 0.9f)
        val width = 0.06f + 0.03f * amount.coerceIn(1, 6)
        for (i in 0 until s.count) {
            val d = s.x[i] * nx + (s.y[i] - 0.5f) * ny + s.z[i] * nz
            out[i] = hue(t * 0.05f + d * 0.5f, 0.05f + 0.95f * gauss(d - position, width))
        }
    }

    private val palette = arrayOf(
        floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0.55f, 0f), floatArrayOf(0f, 0.8f, 0.1f),
        floatArrayOf(0f, 0.3f, 1f), floatArrayOf(1f, 0f, 0f),
    )

    private fun gradient(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val repeats = amount.coerceIn(1, 8)
        for (i in 0 until s.count) {
            val v = fract(s.y[i] * repeats - t * 0.2f) * 4f
            val k = minOf(v.toInt(), 3)
            val f = smooth(v - k)
            val a = palette[k]
            val b = palette[k + 1]
            out[i] = rgb(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f)
        }
    }

    private fun candyCane(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val arms = amount.coerceIn(1, 6)
        for (i in 0 until s.count) {
            val p = fract(arms * s.angle[i] + 2f * s.y[i] - t * 0.25f)
            var fromCentre = abs(p - 0.75f)
            if (fromCentre > 0.5f) fromCentre = 1f - fromCentre
            val w = smooth((0.25f - fromCentre) / 0.08f + 0.5f)
            out[i] = rgb(1f - 0.25f * w, 0.75f * w, 0.75f * w)
        }
    }

    private fun rainbowSpiral(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val arms = amount.coerceIn(1, 6)
        for (i in 0 until s.count) out[i] = hue(arms * s.angle[i] + 1.5f * s.y[i] - t * 0.15f, 1f)
    }

    private fun ripples(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val count = amount.coerceIn(1, 4)
        val r = FloatArray(s.count)
        val g = FloatArray(s.count)
        val b = FloatArray(s.count) { 0.02f }
        for (k in 0 until count) {
            val time = (t + k * 0.9f) / 2.6f
            val cycle = floor(time).toInt()
            val phase = time - cycle
            val centre = (hash(cycle, k, 3) * (s.count - 1)).toInt()
            val colour = hue(hash(cycle, k, 7), 1f)
            val cr = ((colour shr 16) and 0xFF) / 255f
            val cg = ((colour shr 8) and 0xFF) / 255f
            val cb = (colour and 0xFF) / 255f
            for (i in 0 until s.count) {
                val shell = gauss(distance(s, i, s.x[centre], s.y[centre], s.z[centre]) - 1.1f * phase, 0.06f) * (1f - phase)
                r[i] += cr * shell
                g[i] += cg * shell
                b[i] += cb * shell
            }
        }
        for (i in 0 until s.count) out[i] = rgb(r[i], g[i], b[i])
    }

    private fun ball(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val y = 0.45f + 0.38f * sin(t * 0.7f)
        val reach = s.maxRadius * (1f - 0.8f * y)
        val x = reach * cos(t * 1.3f)
        val z = reach * sin(t * 1.7f + 1f)
        val size = 0.10f + 0.03f * amount.coerceIn(1, 8)
        val colour = hue(t * 0.03f, 1f)
        val cr = ((colour shr 16) and 0xFF) / 255f
        val cg = ((colour shr 8) and 0xFF) / 255f
        val cb = (colour and 0xFF) / 255f
        for (i in 0 until s.count) {
            val glow = gauss(distance(s, i, x, y, z), size)
            out[i] = rgb(cr * glow, cg * glow, 0.03f + cb * glow)
        }
    }

    private fun snow(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val flakes = amount.coerceIn(1, 10) * 4
        val light = FloatArray(s.count)
        for (k in 0 until flakes) {
            val direction = hash(k, 1, 0) * 2f * Math.PI.toFloat()
            val distance = sqrt(hash(k, 2, 0)) * s.maxRadius * 1.05f
            val speed = 0.12f + hash(k, 3, 0) * 0.16f
            val fx = distance * cos(direction)
            val fz = distance * sin(direction)
            val fy = 1.08f - fract(t * speed / 1.16f + hash(k, 4, 0)) * 1.16f
            for (i in 0 until s.count) {
                val dy = s.y[i] - fy
                if (dy > 0.2f || dy < -0.2f) continue
                light[i] += gauss(distance(s, i, fx, fy, fz), 0.07f)
            }
        }
        for (i in 0 until s.count) {
            val v = light[i].coerceIn(0f, 1f)
            out[i] = rgb(v, 0.03f + v, 0.10f + v)
        }
    }

    private fun fire(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val falloff = 2.6f / (amount.coerceIn(1, 8) + 1)
        for (i in 0 until s.count) {
            val heat = 0.6f * noise(s.x[i] * 6f, s.y[i] * 4f - t * 1.2f, s.z[i] * 6f) +
                0.4f * noise(s.x[i] * 12f + 7f, s.y[i] * 8f - t * 2.2f, s.z[i] * 12f)
            val v = (heat * 1.6f + 0.25f - s.y[i] * falloff).coerceIn(0f, 1f)
            out[i] = rgb(v * 3f, v * 3f - 1f, (v * 3f - 2f) * 0.6f)
        }
    }

    private fun fireworks(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val time = t / 4.2f
        val cycle = floor(time).toInt()
        val within = (time - cycle) * 4.2f
        val burstY = 0.55f + hash(cycle, 5, 1) * 0.3f
        val riseTime = burstY / 0.9f
        val colour = hue(hash(cycle, 6, 1), 1f)
        val cr = ((colour shr 16) and 0xFF) / 255f
        val cg = ((colour shr 8) and 0xFF) / 255f
        val cb = (colour and 0xFF) / 255f
        for (i in 0 until s.count) {
            if (within < riseTime) {
                val below = within * 0.9f - s.y[i]
                val v = if (below < 0f) gauss(below, 0.02f) else exp(-below / 0.10f) * 0.8f
                out[i] = rgb(v, v * 0.8f, v * 0.4f)
            } else {
                val since = within - riseTime
                val shell = gauss(distance(s, i, 0f, burstY, 0f) - 0.95f * (1f - exp(-2.2f * since)), 0.08f)
                val sparkle = 0.4f + 0.6f * hash(i, (t * 12f).toInt(), 17)
                val v = shell * exp(-1.3f * since) * sparkle
                out[i] = rgb(cr * v, cg * v, cb * v)
            }
        }
    }

    // ---------- rainbows, wheels and beams ----------

    private fun coordinate(s: TreeShape, axis: Int) = when (axis) {
        0 -> s.x
        1 -> s.y
        else -> s.z
    }

    private fun rainbowAlong(s: TreeShape, t: Float, amount: Int, out: IntArray, axis: Int) {
        val v = coordinate(s, axis)
        var low = Float.MAX_VALUE
        for (i in 0 until s.count) low = minOf(low, v[i])
        for (i in 0 until s.count) out[i] = hue(t * 0.2f + (v[i] - low) * maxOf(1, amount), 1f)
    }

    private fun threeBands(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        for (i in 0 until s.count) {
            val level = fract(s.y[i].coerceIn(0f, 0.999f) + t * 0.2f)
            out[i] = if (level < 1f / 3f) rgb(1f, 0f, 0f) else if (level < 2f / 3f) rgb(0f, 1f, 0f) else rgb(0f, 0f, 1f)
        }
    }

    private fun around(s: TreeShape, i: Int, a: Int, b: Int): Float =
        ((atan2(coordinate(s, a)[i], coordinate(s, b)[i]) + Math.PI) / (2 * Math.PI)).toFloat()

    private fun wheel(s: TreeShape, t: Float, amount: Int, out: IntArray, a: Int, b: Int) {
        for (i in 0 until s.count) out[i] = hue(t * 0.3f + around(s, i, a, b) * maxOf(1, amount), 1f)
    }

    private fun beam(s: TreeShape, t: Float, amount: Int, out: IntArray, a: Int, b: Int) {
        for (i in 0 until s.count) {
            val p = fract(around(s, i, a, b) + t * 0.15f)
            out[i] = when {
                p < 0.2f -> rgb(0f, 0f, p / 0.2f)
                p < 0.53f -> hue(p * maxOf(1, amount) / 0.33f, 1f)
                p < 0.73f -> rgb(0f, 0f, (0.73f - p) / 0.2f)
                else -> rgb(0f, 0f, 0f)
            }
        }
    }
}
