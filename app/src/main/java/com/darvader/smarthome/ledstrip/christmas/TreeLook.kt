package com.darvader.smarthome.ledstrip.christmas

import com.darvader.smarthome.ledstrip.christmas.music.MusicAnalyser
import com.darvader.smarthome.ledstrip.christmas.music.MusicSignal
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
    /** Whether the effect follows what the phone's microphone hears. */
    val music: Boolean get() = command.startsWith("treeMusic")

    /** Whether the effect is lettering, whose Amount is the direction it is turned to. */
    val lettering: Boolean get() = command == "treeLetters" || command == "treeTicker"

    /** Highest value of the Amount slider. */
    val largestAmount: Int get() = if (lettering) TreeEffects.FACINGS else 10

    /** Fills [out] with the colour of every LED of [shape] at time [t] seconds. */
    fun paint(shape: TreeShape, t: Float, amount: Int, out: IntArray) = painter(shape, t, amount, out)
}

object TreeEffects {
    /** Christmas moods: candles, glitter, ornaments, and a few shows. */
    val festive = listOf(
        TreeEffect("treeCandles", "Candlelight", "Flicker", 4, 0f, ::candles),
        TreeEffect("treeTwinkle", "Twinkle", "Sparkles", 4, 0.5f, ::twinkle),
        TreeEffect("treeBaubles", "Baubles", "Baubles", 3, 6f, ::baubles),
        TreeEffect("treeRibbon", "Golden ribbon", "Turns", 3, 0f, ::ribbon),
        TreeEffect("treeStarShower", "Star shower", "Bands", 2, 0.4f, ::starShower),
        TreeEffect("treeComets", "Comets", "Comets", 3, 2.2f, ::comets),
        TreeEffect("treeAurora", "Northern lights", "Detail", 2, 0f, ::aurora),
        TreeEffect("treeOcean", "Ocean", "Water level", 4, 0f, ::ocean),
        TreeEffect("treeHeartbeat", "Heartbeat", "Colour", 1, 0.25f, ::heartbeat),
        TreeEffect("treeLava", "Lava lamp", "Detail", 2, 0f, ::lava),
    )

    /** "Merry Christmas" written on the side of the tree that faces the viewer. */
    val greeting = listOf(
        TreeEffect("treeLetters", "Letter by letter", "Turn the text", 1, 1.2f, ::letters),
        TreeEffect("treeTicker", "Scrolling text", "Turn the text", 1, 3.55f, ::ticker),
    )

    /** Effects that follow the music the phone hears. */
    val music = listOf(
        TreeEffect("treeMusicBars", "Equaliser", "Bars", 4, 0.06f, ::musicBars),
        TreeEffect("treeMusicPulse", "Beat", null, 1, 0.2f, ::musicPulse),
        TreeEffect("treeMusicLayers", "Sound layers", null, 1, 0.05f, ::musicLayers),
    )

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

    val all = festive + greeting + music + shapes + rainbows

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

    // ---------- music ----------

    private val heard = MusicSignal.Frame()
    private val part = FloatArray(3)

    /** Red, green and blue of a fully saturated colour, into [part]. */
    private fun hueParts(h: Float) {
        val p = fract(h) * 6f
        val k = p.toInt()
        val f = p - k
        when (k) {
            0 -> { part[0] = 1f; part[1] = f; part[2] = 0f }
            1 -> { part[0] = 1f - f; part[1] = 1f; part[2] = 0f }
            2 -> { part[0] = 0f; part[1] = 1f; part[2] = f }
            3 -> { part[0] = 0f; part[1] = 1f - f; part[2] = 1f }
            4 -> { part[0] = f; part[1] = 0f; part[2] = 1f }
            else -> { part[0] = 1f; part[1] = 0f; part[2] = 1f - f }
        }
    }

    /** Bars around the trunk, bass in red through to treble in violet. */
    private fun musicBars(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val m = MusicSignal.frame(t, heard)
        val bars = amount.coerceIn(1, 10) + 2
        val height = FloatArray(bars)
        for (k in 0 until bars) {
            val from = k * MusicAnalyser.BANDS / bars
            val to = maxOf((k + 1) * MusicAnalyser.BANDS / bars, from + 1)
            var level = 0f
            for (b in from until minOf(to, MusicAnalyser.BANDS)) level = maxOf(level, m.bands[b])
            height[k] = 0.04f + 0.96f * level
        }
        val turn = t * 0.015f
        for (i in 0 until s.count) {
            val a = fract(s.angle[i] + turn) * bars
            val k = a.toInt().coerceAtMost(bars - 1)
            val inside = smooth((0.5f - abs(a - k - 0.5f)) / 0.12f)
            val fill = smooth((height[k] - s.y[i]) / 0.05f + 0.5f)
            out[i] = hue(0.76f * k / bars, inside * fill * (0.3f + 0.7f * (s.y[i] / height[k]).coerceIn(0f, 1f)))
        }
    }

    /** A shell of a new colour runs out from the middle on every beat. */
    private fun musicPulse(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val m = MusicSignal.frame(t, heard)
        val reach = 1.2f
        hueParts(m.hue)
        val glow = 0.04f + 0.42f * m.bass + 0.2f * m.beat
        val baseR = part[0] * glow
        val baseG = part[1] * glow
        val baseB = part[2] * glow
        val shellColour = FloatArray(MusicSignal.SHELLS * 3)
        for (k in 0 until MusicSignal.SHELLS) {
            hueParts(m.shellHue[k])
            for (c in 0..2) shellColour[k * 3 + c] = 0.75f * part[c] + 0.25f
        }
        val tick = (t * 20f).toInt()
        for (i in 0 until s.count) {
            var r = baseR
            var g = baseG
            var b = baseB
            val fromCentre = distance(s, i, 0f, 0.4f, 0f)
            for (k in 0 until MusicSignal.SHELLS) {
                val radius = 1.5f * m.shellAge[k]
                if (radius < 0f || radius > reach) continue
                val off = (fromCentre - radius) / 0.07f
                val shell = exp(-off * off) * (1f - radius / reach)
                r += shellColour[k * 3] * shell
                g += shellColour[k * 3 + 1] * shell
                b += shellColour[k * 3 + 2] * shell
            }
            if (m.treble > 0.08f && hash(i, tick, 19) > 1f - 0.22f * m.treble) {
                r += 0.8f * m.treble
                g += 0.8f * m.treble
                b += 0.8f * m.treble
            }
            out[i] = rgb(r, g, b)
        }
    }

    /** The tree as the spectrum: bass at the bottom, treble at the tip. */
    private fun musicLayers(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val m = MusicSignal.frame(t, heard)
        val last = MusicAnalyser.BANDS - 1
        for (i in 0 until s.count) {
            val y = s.y[i].coerceIn(0f, 1f)
            val position = y * last
            val k = position.toInt().coerceAtMost(last - 1)
            val level = m.bands[k] + (m.bands[k + 1] - m.bands[k]) * (position - k)
            out[i] = hue(0.02f + 0.72f * y + t * 0.01f, 0.03f + 0.97f * (level * sqrt(level) + 0.18f * m.beat))
        }
    }

    // ---------- lettering ----------

    /** Directions the lettering can be turned to, 15 degrees apart (TREE_FACINGS on the controller). */
    const val FACINGS = 24

    /** The angle around the trunk, in radians, that lettering with the setting [amount] looks to. */
    fun facingAngle(amount: Int): Float = (amount.coerceIn(1, FACINGS) - 1) * (2f * Math.PI.toFloat() / FACINGS)

    private const val LETTERING = "MERRY CHRISTMAS"

    /** Letters as lines on a grid of 8 x 8: two digits (x, y) per point, a space lifts the pen. */
    private val letterShapes = mapOf(
        'M' to "0008448880", 'E' to "88080080 0464", 'R' to "00086887856404 4480", 'Y' to "084488 4440",
        'C' to "8768280602206081", 'H' to "0008 8088 0484", 'I' to "4048",
        'S' to "876828070524648381602001", 'T' to "0888 4840", 'A' to "004880 2363",
    )

    private class Letter(
        index: Int, centre: Float, width: Float, height: Float, bottom: Float, val light: Float,
        /** How much of the letter is written already, 0..1. */
        written: Float = 1f,
    ) {
        val gold = index % 2 == 1

        /** x, y, dx, dy of every line. */
        private val lines = ArrayList<FloatArray>()

        init {
            for (stroke in letterShapes[LETTERING[index]].orEmpty().split(' ')) {
                val points = stroke.chunked(2).filter { it.length == 2 }.map {
                    Pair(centre + ((it[0] - '0') / 8f - 0.5f) * width, bottom + (it[1] - '0') / 8f * height)
                }
                points.zipWithNext { a, b -> lines.add(floatArrayOf(a.first, a.second, b.first - a.first, b.second - a.second)) }
            }
            // Only the part the pen has come to is kept.
            var left = written * lines.sumOf { sqrt(it[2] * it[2] + it[3] * it[3]).toDouble() }.toFloat()
            val all = ArrayList(lines)
            lines.clear()
            for (line in all) {
                if (left <= 0f) break
                val length = sqrt(line[2] * line[2] + line[3] * line[3])
                val part = minOf(1f, left / length)
                lines.add(floatArrayOf(line[0], line[1], line[2] * part, line[3] * part))
                left -= length
            }
        }

        /** 1 on a line of the letter, 0 away from it. */
        fun ink(x: Float, y: Float): Float {
            var nearest = 1f
            for (line in lines) {
                var ox = x - line[0]
                var oy = y - line[1]
                val along = ((ox * line[2] + oy * line[3]) / (line[2] * line[2] + line[3] * line[3])).coerceIn(0f, 1f)
                ox -= along * line[2]
                oy -= along * line[3]
                nearest = minOf(nearest, ox * ox + oy * oy)
            }
            return smooth((0.067f - sqrt(nearest)) / 0.035f)
        }
    }

    /** The letters on the side of the tree they are turned to; [party] makes the whole tree glitter. */
    private fun lettering(s: TreeShape, amount: Int, letters: List<Letter>, reach: Float, party: Float, tick: Int, out: IntArray) {
        val turn = facingAngle(amount)
        val c = cos(turn)
        val sn = sin(turn)
        for (i in 0 until s.count) {
            val x = s.x[i] * c + s.z[i] * sn
            val z = s.z[i] * c - s.x[i] * sn
            val y = s.y[i]
            var r = 0f
            var g = 0f
            var b = 0f
            val visible = smooth((z + 0.10f) / 0.08f) * smooth((reach - abs(x)) / 0.06f)
            if (visible > 0f) {
                for (letter in letters) {
                    val ink = letter.ink(x, y) * visible * letter.light
                    r += (1f - r) * ink
                    g += ((if (letter.gold) 0.72f else 0.95f) - g) * ink
                    b += ((if (letter.gold) 0.15f else 0.85f) - b) * ink
                }
            }
            val star = gauss(1f - y, 0.042f)
            r += star
            g += 0.72f * star
            b += 0.2f * star
            if (party > 0f) {
                val sparkle = if (hash(i, tick, 23) > 0.9f) party else 0f
                r += (0.7f - r) * party + sparkle
                g += (0.48f - g) * party + sparkle
                b += (0.12f - b) * party + sparkle
            }
            out[i] = rgb(r, g, b)
        }
    }

    /** One large letter after the other, then the whole tree glitters. */
    private fun letters(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        fun lengthOf(index: Int) = if (index == LETTERING.length) 3f else if (LETTERING[index] == ' ') 0.8f else 2f
        var clock = t % (0..LETTERING.length).sumOf { lengthOf(it).toDouble() }.toFloat()
        var index = 0
        while (index < LETTERING.length && clock >= lengthOf(index)) clock -= lengthOf(index++)
        val length = lengthOf(index)
        if (index == LETTERING.length) {
            val party = smooth(clock / 0.5f) * smooth((length - clock) / 0.5f)
            lettering(s, amount, emptyList(), 1f, party, (t * 8f).toInt(), out)
        } else {
            val light = smooth((length - 0.15f - clock) / 0.2f)
            lettering(s, amount, listOf(Letter(index, 0f, 0.56f, 0.62f, 0.05f, light, (clock / 0.7f).coerceAtMost(1f))), 1f, 0f, 0, out)
        }
    }

    /** The text running past from right to left. */
    private fun ticker(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val reach = 0.40f
        fun advance(c: Char) = if (c == ' ' || c == 'I') 0.45f else 0.80f
        val length = LETTERING.sumOf { advance(it).toDouble() }.toFloat()
        var x = reach - (0.45f * t) % (length + 2f * reach + 0.2f)
        val visible = ArrayList<Letter>()
        for (k in LETTERING.indices) {
            val centre = x + advance(LETTERING[k]) / 2f
            x += advance(LETTERING[k])
            if (LETTERING[k] != ' ' && abs(centre) < reach + 0.33f) visible.add(Letter(k, centre, 0.50f, 0.60f, 0.05f, 1f))
        }
        lettering(s, amount, visible, reach, 0f, 0, out)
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

    // ---------- festive ----------

    private fun candles(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val restless = amount.coerceIn(1, 8) / 8f
        for (i in 0 until s.count) {
            var flame = 0.55f + 0.45f * noise(i * 1.7f, t * 2.2f, 3f)
            flame *= 0.75f + 0.25f * noise(i * 0.9f + 40f, t * 7f, 9f)
            val v = 1f - restless * (1f - flame)
            out[i] = rgb(v, v * 0.55f, v * 0.12f)
        }
    }

    private fun twinkle(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val share = 0.04f * amount.coerceIn(1, 10)
        for (i in 0 until s.count) {
            val phase = t / 1.2f + hash(i, 7, 1)
            val k = floor(phase).toInt()
            var sparkle = 0f
            if (hash(i, k, 2) < share) {
                val e = sin(Math.PI.toFloat() * (phase - k))
                sparkle = e * e
            }
            out[i] = rgb(0.10f + sparkle, 0.06f + 0.9f * sparkle, 0.02f + 0.6f * sparkle)
        }
    }

    private val baubleColours = arrayOf(
        floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 0.65f, 0.05f), floatArrayOf(0.05f, 0.2f, 1f),
        floatArrayOf(0.8f, 0.8f, 0.9f), floatArrayOf(0.9f, 0f, 0.5f), floatArrayOf(0f, 0.8f, 0.7f),
    )

    private fun baubles(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val period = 12f
        val count = 6 + 2 * amount.coerceIn(1, 8)
        val epoch = floor(t / period).toInt()
        val within = t - epoch * period
        val fade = smooth(within / 1.5f) * smooth((period - within) / 1.5f)
        val centres = IntArray(count) { (hash(it, epoch, 5) * (s.count - 1)).toInt() }
        for (i in 0 until s.count) {
            var r = 0f
            var g = 0.10f
            var b = 0.02f
            for (k in 0 until count) {
                val c = centres[k]
                val d = distance(s, i, s.x[c], s.y[c], s.z[c])
                if (d > 0.2f) continue
                val glow = gauss(d, 0.07f) * fade
                val colour = baubleColours[k % 6]
                r += colour[0] * glow
                g += colour[1] * glow
                b += colour[2] * glow
            }
            out[i] = rgb(r, g, b)
        }
    }

    private fun ribbon(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val turns = amount.coerceIn(1, 6)
        val tick = (t * 8f).toInt()
        for (i in 0 until s.count) {
            val p = fract(s.angle[i] + turns * s.y[i] - t * 0.08f)
            val band = smooth((0.09f - abs(p - 0.5f)) / 0.04f + 0.5f)
            val sparkle = if (band > 0.5f && hash(i, tick, 3) > 0.92f) 1f else 0f
            out[i] = rgb(band + sparkle, 0.16f * (1f - band) + 0.62f * band + sparkle, 0.03f * (1f - band) + 0.08f * band + sparkle)
        }
    }

    private fun aurora(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val scale = 0.6f + 0.4f * amount.coerceIn(1, 6)
        for (i in 0 until s.count) {
            val x = s.x[i] * scale
            val y = s.y[i]
            val z = s.z[i] * scale
            val curtain = noise(x * 2.5f + t * 0.15f, y * scale * 1.2f - t * 0.08f, z * 2.5f)
            val tint = noise(x * 1.5f, y * scale * 2f + t * 0.1f, z * 1.5f + 5f)
            val v = smooth((curtain - 0.35f) * 2.5f) * (0.35f + 0.65f * y)
            val colour = hue(0.33f + 0.45f * tint, v)
            out[i] = colour or ((0.02f * 255f).toInt())
        }
    }

    private fun comets(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val count = amount.coerceIn(1, 6)
        for (i in 0 until s.count) {
            val y = s.y[i]
            var r = 0f
            var g = 0f
            var b = 0.02f
            for (k in 0 until count) {
                val progress = fract(t * 0.18f * (1f + 0.13f * k) + k.toFloat() / count)
                val behind = progress * 1.3f - 0.1f - y
                if (behind < -0.06f || behind > 0.9f) continue
                var off = abs(s.angle[i] - fract(k * 0.37f + (y + 0.1f) / 1.3f * 2.5f))
                if (off > 0.5f) off = 1f - off
                val v = gauss(off, 0.075f) * (if (behind < 0f) gauss(behind, 0.03f) else exp(-behind / 0.32f))
                if (v < 0.01f) continue
                val white = exp(-abs(behind) / 0.04f)
                val colour = hue(k.toFloat() / count + t * 0.02f, 1f)
                val cr = ((colour shr 16) and 0xFF) / 255f
                val cg = ((colour shr 8) and 0xFF) / 255f
                val cb = (colour and 0xFF) / 255f
                r += v * (cr + white * (1f - cr))
                g += v * (cg + white * (1f - cg))
                b += v * (cb + white * (1f - cb))
            }
            out[i] = rgb(r, g, b)
        }
    }

    private fun ocean(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val level = 0.15f + 0.08f * amount.coerceIn(1, 8)
        val tick = (t * 3f).toInt()
        val turn = 2f * Math.PI.toFloat()
        for (i in 0 until s.count) {
            val a = s.angle[i]
            val surface = level + 0.10f * sin(turn * (a * 2f + t * 0.12f)) + 0.05f * sin(turn * (a * 5f - t * 0.21f))
            val depth = surface - s.y[i]
            out[i] = if (depth > 0f) {
                val shallow = exp(-depth * 4f)
                val foam = gauss(depth, 0.03f)
                rgb(foam, 0.15f + 0.5f * shallow + foam, 0.45f + 0.45f * shallow + foam)
            } else {
                val star = if (hash(i, tick, 11) > 0.985f) 0.8f else 0f
                rgb(0.01f + star, 0.01f + star, 0.06f + star)
            }
        }
    }

    private fun heartbeat(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val colour = (amount.coerceIn(1, 8) - 1) / 8f
        for (i in 0 until s.count) {
            val f = fract((t - distance(s, i, 0f, 0.4f, 0f) * 0.9f) / 1.4f)
            val v = 0.07f + 0.93f * (gauss(f - 0.08f, 0.05f) + 0.6f * gauss(f - 0.30f, 0.06f)).coerceIn(0f, 1f)
            out[i] = hue(colour, v)
        }
    }

    private fun starShower(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val bands = amount.coerceIn(1, 6)
        val tick = (t * 10f).toInt()
        val turn = 2f * Math.PI.toFloat()
        for (i in 0 until s.count) {
            val y = s.y[i]
            val wave = sin(turn * (y * bands * 0.8f + t * 0.35f))
            var v = if (wave > 0f) wave * wave * wave * wave * wave * wave else 0f
            v *= 0.55f + 0.45f * hash(i, tick, 13)
            val star = gauss(1f - y, 0.09f)
            out[i] = rgb(0.04f + v + star, 0.03f + 0.72f * v + star, 0.18f * v + star)
        }
    }

    private fun lava(s: TreeShape, t: Float, amount: Int, out: IntArray) {
        val scale = 1.5f + 0.6f * amount.coerceIn(1, 6)
        for (i in 0 until s.count) {
            val x = s.x[i] * scale
            val y = s.y[i] * scale
            val z = s.z[i] * scale
            val v = noise(x, y * 0.7f - t * 0.12f, z + t * 0.05f)
            val w = noise(x * 0.5f + 9f, y * 0.5f + t * 0.04f, z * 0.5f)
            out[i] = hue(t * 0.01f + 0.6f * w + 0.25f * v, 0.2f + 0.8f * smooth(v * 1.6f - 0.3f))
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
