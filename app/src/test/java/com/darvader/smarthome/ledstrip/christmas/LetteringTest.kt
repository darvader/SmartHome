package com.darvader.smarthome.ledstrip.christmas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class LetteringTest {
    private val shape = TreeShape.cone(550)
    private val out = IntArray(shape.count)
    private val letters = TreeEffects.byCommand("treeLetters")!!
    private val ticker = TreeEffects.byCommand("treeTicker")!!

    /** LEDs that belong to a letter: white or gold, below the star at the tip. */
    private fun lettered(effect: TreeEffect, t: Float, amount: Int): List<Int> {
        effect.paint(shape, t, amount, out)
        return (0 until shape.count).filter { shape.y[it] < 0.8f && ((out[it] shr 16) and 0xFF) > 128 }
    }

    @Test
    fun everyLetterIsDrawnAndTheGapBetweenTheWordsIsNot() {
        // MERRY takes two seconds per letter, the space 0.8 s, then CHRISTMAS.
        for (k in 0 until 5) assertTrue("letter $k", lettered(letters, 2f * k + 1.2f, 1).size > 12)
        assertEquals(0, lettered(letters, 10.4f, 1).size)
        for (k in 0 until 9) assertTrue("letter ${k + 6}", lettered(letters, 10.8f + 2f * k + 1.2f, 1).size > 12)
    }

    @Test
    fun lettersAreDarkBetweenEachOther() {
        assertEquals(0, lettered(letters, 5.98f, 1).size)
    }

    @Test
    fun onlyTheSideTurnedToIsWrittenOn() {
        for (amount in listOf(1, 7, 13, 24)) {
            val a = TreeEffects.facingAngle(amount)
            for (effect in listOf(letters, ticker)) {
                val lit = lettered(effect, if (effect === letters) 5.2f else 3.55f, amount)
                assertTrue(lit.size > 12)
                for (i in lit) assertTrue(shape.z[i] * cos(a) - shape.x[i] * sin(a) > -0.1f)
            }
        }
    }

    @Test
    fun theLetterStandsUprightAndIsNotMirrored() {
        // E: its spine is on the left of the viewer, x < 0 seen from the front.
        val lit = lettered(letters, 3.2f, 1)
        assertTrue(lit.count { shape.x[it] < -0.12f } > lit.count { shape.x[it] > 0.12f })
    }

    @Test
    fun aLetterIsWrittenBitByBit() {
        val begun = lettered(letters, 2.2f, 1).size
        val half = lettered(letters, 2.4f, 1).size
        assertTrue(begun < half && half < lettered(letters, 3.2f, 1).size)
    }

    @Test
    fun theTreeEndsInGlitter() {
        assertTrue(lettered(letters, 28.8f + 1.5f, 1).size > 400)
    }
}
