package com.darvader.smarthome.ledstrip.christmas.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class MusicAnalyserTest {
    private val rate = 44_100

    /** Feeds [seconds] of sound, sample by sample from [sound] (time in seconds -> -1..1). */
    private fun feed(analyser: MusicAnalyser, seconds: Double, sound: (Double) -> Double): Int {
        val hop = ShortArray(MusicAnalyser.HOP)
        var beats = 0
        var n = 0L
        while (n < seconds * rate) {
            for (i in hop.indices) hop[i] = (sound((n + i) / rate.toDouble()).coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
            if (analyser.add(hop)) beats++
            n += hop.size
        }
        return beats
    }

    @Test
    fun aToneLightsItsOwnBandOnly() {
        val analyser = MusicAnalyser(rate)
        feed(analyser, 1.0) { 0.2 * sin(2 * PI * 1000 * it) }
        val loudest = analyser.bands.indices.maxByOrNull { analyser.bands[it] }!!
        assertEquals("1 kHz falls into band 9", 9, loudest)
        assertTrue("band 9 is ${analyser.bands[9]}", analyser.bands[9] > 0.9f)
        assertEquals(0f, analyser.bands[0], 0.05f)
        assertEquals(0f, analyser.bands[15], 0.05f)
        assertTrue(analyser.mid > 0.9f)
        assertEquals(0f, analyser.bass, 0.05f)
    }

    @Test
    fun aQuietRoomStaysDark() {
        val analyser = MusicAnalyser(rate)
        val random = Random(3)
        val beats = feed(analyser, 3.0) { random.nextGaussian() * 0.0003 }
        assertEquals(0, beats)
        for (b in analyser.bands.indices) assertEquals("band $b", 0f, analyser.bands[b], 0.001f)
    }

    @Test
    fun quietMusicFillsTheRangeLikeLoudMusic() {
        for (amplitude in doubleArrayOf(0.02, 0.5)) {
            val analyser = MusicAnalyser(rate)
            feed(analyser, 1.0) { amplitude * sin(2 * PI * 300 * it) }
            assertTrue("amplitude $amplitude gives ${analyser.mid}", analyser.mid > 0.9f)
        }
    }

    @Test
    fun aBassDrumOnEveryBeatIsCounted() {
        val analyser = MusicAnalyser(rate)
        val random = Random(5)
        val period = 0.5 // 120 beats a minute
        val beats = feed(analyser, 8.0) { t ->
            val since = t % period
            val drum = 0.5 * exp(-since / 0.07) * sin(2 * PI * 80 * since)
            drum + 0.04 * sin(2 * PI * 440 * t) + 0.03 * sin(2 * PI * 2500 * t) + 0.003 * random.nextGaussian()
        }
        assertTrue("16 drum hits gave $beats beats", beats in 15..17)
        assertEquals(beats, analyser.beatCount)
    }

    @Test
    fun aSteadyToneHasNoBeat() {
        val analyser = MusicAnalyser(rate)
        val random = Random(8)
        val beats = feed(analyser, 6.0) { 0.2 * sin(2 * PI * 110 * it) + 0.01 * random.nextGaussian() }
        assertTrue("$beats beats", beats <= 1)
    }

    @Test
    fun packetIsWhatTheTreeExpects() {
        val analyser = MusicAnalyser(rate)
        feed(analyser, 0.5) { 0.2 * sin(2 * PI * 1000 * it) }
        val packet = analyser.packet()
        assertEquals(6 + 5 + MusicAnalyser.BANDS, packet.size)
        assertEquals("music=", String(packet, 0, 6, Charsets.US_ASCII))
        assertEquals(analyser.beatCount.toByte(), packet[6])
        assertTrue("band 9 as a byte: ${packet[11 + 9].toInt() and 0xFF}", (packet[11 + 9].toInt() and 0xFF) > 230)
    }
}
