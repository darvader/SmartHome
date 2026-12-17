package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.BeaconCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeaconCodeTest {
    private val code = BeaconCode(550)

    /** The same values are reported by the firmware at /tree/info?code=N. */
    @Test
    fun matchesFirmwareCodewords() {
        assertEquals(828, code.codebookSize)
        assertEquals(0x3C14, code.words[0])
        assertEquals(0x4D42, code.words[1])
        assertEquals(0x2A54, code.words[2])
        assertEquals(0x3606, code.words[549])
    }

    @Test
    fun everyWordMapsBackToItsLed() {
        for (led in 0 until 550) assertEquals(led, code.ledOf(code.words[led]))
        assertEquals(550, code.words.toSet().size)
    }

    @Test
    fun anyTwoWordsDifferInAtLeastFourSlots() {
        for (a in 0 until 550) {
            for (b in a + 1 until 550) {
                assertTrue(Integer.bitCount(code.words[a] xor code.words[b]) >= 4)
            }
        }
    }

    @Test
    fun singleBitErrorsAreNeverAnotherLed() {
        for (led in 0 until 550) {
            for (bit in 0 until 15) assertEquals(-1, code.ledOf(code.words[led] xor (1 shl bit)))
        }
    }
}
