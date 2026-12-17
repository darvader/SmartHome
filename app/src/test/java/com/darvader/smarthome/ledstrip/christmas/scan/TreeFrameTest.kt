package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.LedSolution
import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeFrame
import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32
import kotlin.math.cos
import kotlin.math.sin

class TreeFrameTest {
    private val count = 200
    private val axisX = 0.7
    private val axisZ = -1.3
    private val floor = 0.25

    /** Angle of every LED: the strip has an LED every 8 cm, so it turns faster where the cone is thin. */
    private val angles = DoubleArray(count).also {
        for (i in 1 until count) it[i] = it[i - 1] + 0.08 / radiusAt(i - 1)
    }

    private fun heightAt(i: Int) = 1.5 * i / (count - 1)
    private fun radiusAt(i: Int) = 0.6 * (1.0 - heightAt(i) / 1.9)

    /** A strip wound up a cone, 1.5 m high, somewhere in the room (scan coordinates, y up). */
    private fun truth(i: Int): DoubleArray =
        doubleArrayOf(radiusAt(i) * sin(angles[i]), heightAt(i), radiusAt(i) * cos(angles[i]))

    private fun solution(i: Int, weak: Boolean = false): LedSolution {
        val p = truth(i)
        return LedSolution(p[0] + axisX, p[1] + floor, p[2] + axisZ, 20, 2, 30.0, 0.1, 20, weak)
    }

    private fun build(leds: Array<LedSolution?>): TreeModel {
        // The scan started straight "south" of the tree: +z of the tree frame is +z of the room.
        val model = TreeFrame.build(leds, doubleArrayOf(axisX, 1.2, axisZ + 2.0))
        assertNotNull(model)
        return model!!
    }

    @Test
    fun putsTheOriginOnTheTrunkAndTheFrontTowardsTheStart() {
        val model = build(Array(count) { solution(it) })
        assertEquals(count, model.measuredCount)
        // The bottom is the 3 % height quantile, so heights are shifted by that much.
        val shift = truth(((count - 1) * 0.03).toInt())[1]
        for (i in 0 until count) {
            val p = truth(i)
            assertEquals("x of $i", p[0], model.xyz[i * 3].toDouble(), 0.02)
            assertEquals("y of $i", p[1] - shift, model.xyz[i * 3 + 1].toDouble(), 0.001)
            assertEquals("z of $i", p[2], model.xyz[i * 3 + 2].toDouble(), 0.02)
        }
        assertEquals(1.5 - shift, model.heightM.toDouble(), 0.001)
    }

    @Test
    fun fillsUnseenLedsAlongTheWinding() {
        val leds = Array<LedSolution?>(count) { solution(it) }
        for (i in 80 until 92) leds[i] = null // more than half a turn
        val model = build(leds)
        assertEquals(count - 12, model.measuredCount)
        for (i in 80 until 92) {
            assertFalse(model.measured[i])
            val p = truth(i)
            assertEquals("x of $i", p[0], model.xyz[i * 3].toDouble(), 0.04)
            assertEquals("z of $i", p[2], model.xyz[i * 3 + 2].toDouble(), 0.04)
        }
    }

    @Test
    fun dropsPositionsThatDoNotFitTheStrip() {
        val leds = Array<LedSolution?>(count) { solution(it) }
        // A reflection: LED 50 far from its neighbours. A weak one that fits, a weak one alone.
        leds[50] = LedSolution(axisX + 2.0, floor + 0.4, axisZ + 1.0, 20, 2, 30.0, 0.1, 20, false)
        leds[120] = solution(120, weak = true)
        for (i in 150 until 170) leds[i] = null
        leds[160] = solution(160, weak = true)
        val model = build(leds)
        assertFalse(model.measured[50])
        assertTrue(model.measured[120])
        assertFalse(model.measured[160])
        assertEquals(2, model.rejected)
    }

    @Test
    fun blobHasTheFormatTheControllerExpects() {
        val model = build(Array(count) { solution(it) })
        val blob = model.toBlob()
        assertEquals(12 + count * 6, blob.size)
        assertEquals("TRE1", String(blob, 0, 4))
        assertEquals(count, (blob[4].toInt() and 0xFF) or ((blob[5].toInt() and 0xFF) shl 8))
        val heightMm = (blob[6].toInt() and 0xFF) or ((blob[7].toInt() and 0xFF) shl 8)
        assertEquals(Math.round(model.heightM * 1000f), heightMm)
        val crc = CRC32().apply { update(blob, 12, count * 6) }.value
        assertEquals(String.format("%08x", crc), TreeModel.crcHex(blob))
        // Last LED: at the top, so its y in millimetres is the height.
        val o = 12 + (count - 1) * 6
        val y = (blob[o + 2].toInt() and 0xFF) or (blob[o + 3].toInt() shl 8)
        assertEquals(heightMm, y)
    }
}
