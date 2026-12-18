package com.darvader.smarthome.ui

import android.graphics.Color
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Small pictures for [DotMatrixView]: each device of the house as a handful of lights. */
object DotPictures {
    const val ROWS = 7

    class Picture(val cells: IntArray, val columns: Int)

    /** Draws [rows], taking each character's colour from [palette]; '.' stays unlit. */
    fun of(rows: Array<String>, palette: Map<Char, Int>): Picture {
        val columns = rows[0].length
        val cells = IntArray(rows.size * columns)
        for (r in rows.indices) for (c in 0 until columns) cells[r * columns + c] = palette[rows[r][c]] ?: 0
        return Picture(cells, columns)
    }

    /** An LED strip: a line of lights running through the rainbow. */
    fun strip(columns: Int = 15): Picture {
        val cells = IntArray(ROWS * columns)
        for (c in 0 until columns) {
            val row = (3 + 2.4f * sin(c * 0.62f)).roundToInt().coerceIn(0, ROWS - 1)
            cells[row * columns + c] = Color.HSVToColor(floatArrayOf(360f * c / columns, 0.75f, 1f))
        }
        return Picture(cells, columns)
    }

    /** A strip showing one colour: what the colour sliders mix. */
    fun line(colour: Int, columns: Int): Picture {
        val cells = IntArray(columns)
        for (c in 0 until columns) cells[c] = colour
        return Picture(cells, columns)
    }

    /** A lamp: bright in the middle with a glow around it. [level] 0..1 dims it; the glow goes first. */
    fun lamp(colour: Int, level: Float = 1f): Picture {
        val columns = 7
        val cells = IntArray(ROWS * columns)
        for (r in 0 until ROWS) for (c in 0 until columns) {
            val d = sqrt(((r - 3) * (r - 3) + (c - 3) * (c - 3)).toFloat())
            val light = when {
                d < 1.5f -> 0.45f + 0.55f * level
                d < 2.6f -> 0.5f * level
                else -> 0f
            }
            if (light > 0.2f) cells[r * columns + c] = scale(colour, light)
        }
        return Picture(cells, columns)
    }

    /** A row of lamps of which the first [lit] are on. */
    fun lamps(colour: Int, lit: Int, count: Int): Picture {
        val columns = count * 2 - 1
        val cells = IntArray(columns)
        for (i in 0 until count) cells[i * 2] = if (i < lit) colour else 0
        return Picture(cells, columns)
    }

    /** The circulation pump: a drop of water. */
    fun drop(colour: Int, highlight: Int): Picture = of(
        arrayOf(
            "...#...",
            "...#...",
            "..###..",
            ".##o##.",
            ".#o###.",
            ".#####.",
            "..###..",
        ),
        mapOf('#' to colour, 'o' to highlight),
    )

    /** The booster: power rising in steps. */
    fun steps(low: Int, high: Int): Picture = of(
        arrayOf(
            "......c",
            "......c",
            "....b.c",
            "....b.c",
            "..a.b.c",
            "..a.b.c",
            "a.a.b.c",
        ),
        mapOf('a' to low, 'b' to mix(low, high, 0.5f), 'c' to high),
    )

    fun scale(colour: Int, light: Float): Int {
        val l = light.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(colour) * l).roundToInt(), (Color.green(colour) * l).roundToInt(), (Color.blue(colour) * l).roundToInt(),
        )
    }

    fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt(),
    )
}

fun DotMatrixView.show(picture: DotPictures.Picture) = show(picture.cells, picture.columns)
