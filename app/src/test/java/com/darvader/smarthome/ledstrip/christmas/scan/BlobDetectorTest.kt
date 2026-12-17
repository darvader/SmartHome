package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.Blob
import com.darvader.smarthome.ledstrip.christmas.scan.core.BlobDetector
import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class BlobDetectorTest {
    private val width = 640
    private val height = 480
    private val y = ByteArray(width * height) { 40 }
    private val u = ByteArray(width * height / 4) { 128.toByte() }
    private val v = ByteArray(width * height / 4) { 128.toByte() }

    /** Paints a square spot of an RGB colour, converted with the BT.601 matrix. */
    private fun spot(cx: Int, cy: Int, half: Int, r: Int, g: Int, b: Int) {
        val luma = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255)
        val cb = (128 - 0.169 * r - 0.331 * g + 0.5 * b).roundToInt().coerceIn(0, 255)
        val cr = (128 + 0.5 * r - 0.419 * g - 0.081 * b).roundToInt().coerceIn(0, 255)
        for (py in cy - half until cy + half) {
            for (px in cx - half until cx + half) {
                y[py * width + px] = luma.toByte()
                u[(py / 2) * (width / 2) + px / 2] = cb.toByte()
                v[(py / 2) * (width / 2) + px / 2] = cr.toByte()
            }
        }
    }

    private fun detect(): List<Blob> {
        val blobs = ArrayList<Blob>()
        BlobDetector().detect(y, u, v, width, height, blobs)
        return blobs.sortedBy { it.u }
    }

    @Test
    fun findsAndClassifiesColouredSpots() {
        spot(100, 100, 4, 255, 0, 0)
        spot(300, 200, 4, 0, 0, 255)
        spot(500, 400, 4, 0, 255, 0)
        val blobs = detect()
        assertEquals(3, blobs.size)
        assertEquals(Cls.RED, blobs[0].cls)
        assertEquals(Cls.BLUE, blobs[1].cls)
        assertEquals(Cls.GREEN, blobs[2].cls)
        assertEquals(100f, blobs[0].u, 0.6f)
        assertEquals(100f, blobs[0].v, 0.6f)
        assertEquals(500f, blobs[2].u, 0.6f)
        assertEquals(400f, blobs[2].v, 0.6f)
    }

    @Test
    fun touchingRedAndBlueSpotsAreAmbiguous() {
        spot(200, 200, 4, 255, 0, 0)
        spot(208, 200, 4, 0, 0, 255)
        val blobs = detect()
        assertEquals(1, blobs.size)
        assertEquals(Cls.AMBIGUOUS, blobs[0].cls)
    }

    /** A dark spot is nothing; a bright spot without colour is reported, but as ambiguous. */
    @Test
    fun darkSpotsAreIgnoredAndWhiteOnesAreAmbiguous() {
        spot(100, 100, 6, 200, 200, 200)
        spot(300, 300, 6, 60, 0, 0)
        val blobs = detect()
        assertEquals(1, blobs.size)
        assertEquals(Cls.AMBIGUOUS, blobs[0].cls)
    }

    /** An over-exposed LED: white core, coloured ring. Found at the core, coloured by the ring. */
    @Test
    fun whiteCoreTakesTheColourOfItsRing() {
        spot(100, 100, 8, 255, 40, 40)
        spot(100, 100, 4, 255, 255, 255)
        spot(300, 100, 8, 60, 60, 255)
        spot(300, 100, 4, 255, 255, 255)
        val blobs = detect()
        assertEquals(2, blobs.size)
        assertEquals(Cls.RED, blobs[0].cls)
        assertEquals(Cls.BLUE, blobs[1].cls)
        assertEquals(100f, blobs[0].u, 0.6f)
        assertEquals(100f, blobs[0].v, 0.6f)
    }

    /** A large evenly bright area (a lit wall) is background, an LED in front of it is found. */
    @Test
    fun findsASpotInFrontOfABrightWall() {
        spot(320, 240, 200, 150, 150, 150)
        spot(320, 240, 4, 255, 0, 0)
        val blobs = detect()
        assertEquals(1, blobs.size)
        assertEquals(Cls.RED, blobs[0].cls)
    }

    /** A pure red or blue light has a low luma (76 and 29 of 255) and must still be found. */
    @Test
    fun findsPureRedAndBlueDespiteTheirLowLuma() {
        spot(100, 100, 4, 255, 0, 0)
        spot(300, 100, 4, 0, 0, 255)
        spot(500, 100, 4, 160, 0, 0)
        val blobs = detect()
        assertEquals(3, blobs.size)
        assertEquals(Cls.RED, blobs[0].cls)
        assertEquals(Cls.BLUE, blobs[1].cls)
        assertEquals(Cls.RED, blobs[2].cls)
        assertTrue(blobs[0].peak >= 249)
    }
}
