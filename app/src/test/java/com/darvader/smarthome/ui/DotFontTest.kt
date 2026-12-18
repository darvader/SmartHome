package com.darvader.smarthome.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DotFontTest {
    @Test
    fun everyCharacterTheScreensShowHasAGlyph() {
        for (c in "0123456789:- ") assertTrue("'$c'", DotFont.has(c))
    }

    @Test
    fun widthsAddUpWithOneColumnBetweenCharacters() {
        assertEquals(0, DotFont.width(""))
        assertEquals(5, DotFont.width("8"))
        assertEquals(11, DotFont.width("12"))
        // Two digits, a colon one dot wide, two digits: what the score and the clock need.
        assertEquals(25, DotFont.width("12:08"))
    }

    @Test
    fun dotsComeFromTheRightCharacter() {
        // "1:" - the one's stem is its middle column, the colon sits right after the gap.
        assertTrue(DotFont.lit("1:", 2, 3))
        assertFalse(DotFont.lit("1:", 5, 2))
        assertTrue(DotFont.lit("1:", 6, 2))
        assertTrue(DotFont.lit("1:", 6, 4))
        assertFalse(DotFont.lit("1:", 6, 3))
        // Outside the text nothing is lit.
        assertFalse(DotFont.lit("8", 5, 0))
        assertFalse(DotFont.lit("8", -1, 0))
        assertFalse(DotFont.lit("8", 0, 7))
    }

    @Test
    fun everyDigitDiffersFromEveryOther() {
        val shapes = "0123456789".map { c ->
            (0 until DotFont.ROWS).joinToString("") { row -> (0 until 5).joinToString("") { col -> if (DotFont.lit(c.toString(), col, row)) "#" else "." } }
        }
        assertEquals(10, shapes.toSet().size)
    }
}
