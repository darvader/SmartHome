package com.darvader.smarthome.ui

/**
 * The characters an LED matrix shows, as 7 rows of dots. Digits are 5 dots wide, like the ones on
 * the real matrix; everything else the screens need is here too.
 */
object DotFont {
    const val ROWS = 7

    private val glyphs: Map<Char, Array<String>> = mapOf(
        '0' to arrayOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
        '1' to arrayOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
        '2' to arrayOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
        '3' to arrayOf(".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###."),
        '4' to arrayOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
        '5' to arrayOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
        '6' to arrayOf("..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."),
        '7' to arrayOf("#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."),
        '8' to arrayOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
        '9' to arrayOf(".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."),
        ':' to arrayOf(".", ".", "#", ".", "#", ".", "."),
        '-' to arrayOf("...", "...", "...", "###", "...", "...", "..."),
        ' ' to arrayOf("..", "..", "..", "..", "..", "..", ".."),
    )

    fun has(c: Char) = glyphs.containsKey(c)

    /** Width of [text] in dots, with one empty column between characters. */
    fun width(text: CharSequence): Int {
        var w = 0
        for (c in text) w += (glyphs[c] ?: glyphs.getValue(' '))[0].length + 1
        return if (w > 0) w - 1 else 0
    }

    /** Whether the dot at ([column], [row]) of [text] is lit. */
    fun lit(text: CharSequence, column: Int, row: Int): Boolean {
        if (row < 0 || row >= ROWS || column < 0) return false
        var x = 0
        for (c in text) {
            val glyph = glyphs[c] ?: glyphs.getValue(' ')
            val w = glyph[0].length
            if (column < x + w) return glyph[row][column - x] == '#'
            x += w + 1
            if (column < x) return false
        }
        return false
    }
}
