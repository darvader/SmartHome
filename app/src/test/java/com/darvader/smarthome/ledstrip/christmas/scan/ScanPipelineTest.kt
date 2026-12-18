package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.BeaconCode
import com.darvader.smarthome.ledstrip.christmas.scan.core.Blob
import com.darvader.smarthome.ledstrip.christmas.scan.core.CameraModel
import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls
import com.darvader.smarthome.ledstrip.christmas.scan.core.FrameObs
import com.darvader.smarthome.ledstrip.christmas.scan.core.Intrinsics
import com.darvader.smarthome.ledstrip.christmas.scan.core.Pose
import com.darvader.smarthome.ledstrip.christmas.scan.core.RayBundle
import com.darvader.smarthome.ledstrip.christmas.scan.core.ScanPipeline
import com.darvader.smarthome.ledstrip.christmas.scan.core.Triangulator
import com.darvader.smarthome.ledstrip.christmas.scan.core.Vec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The scan from blobs to positions, on a simulated walk past a small tree: a camera with a rolling
 * shutter moves on an arc while the LEDs show the beacon.
 */
class ScanPipelineTest {
    private val leds = 60
    private val slotNs = 133_000_000.0 * 1.0001 // the controller's clock runs a little slow
    private val beaconStartNs = 777_000_000.0
    private val frameNs = 33_333_333L
    private val exposureNs = 15_000_000L
    private val skewNs = 27_500_000L
    private val k = Intrinsics(1292.0, 1296.0, 962.0, 541.0, 1920, 1080)
    private val code = BeaconCode(leds)

    /** LEDs on a helix around the vertical axis through the origin, 1.2 m high. */
    private fun ledPosition(i: Int): DoubleArray {
        val h = i.toDouble() / leds
        val radius = 0.45 * (1.0 - 0.8 * h)
        val angle = i * 0.9
        return doubleArrayOf(radius * sin(angle), -0.6 + 1.2 * h, radius * cos(angle))
    }

    /** Camera pose at time [tNs]: on an arc 1.8 m from the axis, looking at it, held upright. */
    private fun cameraPose(tNs: Double): Pose {
        val t = tNs / 1e9
        val angle = -1.0 + 0.1 * t + 0.01 * sin(t * 7.0)
        val position = doubleArrayOf(1.8 * sin(angle), 0.1 * sin(t * 1.3), 1.8 * cos(angle))
        val target = doubleArrayOf(0.02 * sin(t * 5.0), 0.03 * sin(t * 3.1), 0.0)
        val forward = Vec.normalize(Vec.sub(target, position))
        val z = Vec.scale(forward, -1.0)
        // Portrait: the long image axis (camera x) points up.
        val x = Vec.normalize(Vec.sub(doubleArrayOf(0.0, 1.0, 0.0), Vec.scale(z, z[1])))
        val y = Vec.cross(z, x)
        return poseFromAxes(position, x, y, z)
    }

    private fun poseFromAxes(p: DoubleArray, x: DoubleArray, y: DoubleArray, z: DoubleArray): Pose {
        val trace = x[0] + y[1] + z[2]
        val q: DoubleArray
        if (trace > 0) {
            val s = sqrt(trace + 1.0) * 2
            q = doubleArrayOf((y[2] - z[1]) / s, (z[0] - x[2]) / s, (x[1] - y[0]) / s, s / 4)
        } else if (x[0] > y[1] && x[0] > z[2]) {
            val s = sqrt(1.0 + x[0] - y[1] - z[2]) * 2
            q = doubleArrayOf(s / 4, (y[0] + x[1]) / s, (z[0] + x[2]) / s, (y[2] - z[1]) / s)
        } else if (y[1] > z[2]) {
            val s = sqrt(1.0 + y[1] - x[0] - z[2]) * 2
            q = doubleArrayOf((y[0] + x[1]) / s, s / 4, (z[1] + y[2]) / s, (z[0] - x[2]) / s)
        } else {
            val s = sqrt(1.0 + z[2] - x[0] - y[1]) * 2
            q = doubleArrayOf((z[0] + x[2]) / s, (z[1] + y[2]) / s, s / 4, (x[1] - y[0]) / s)
        }
        return Pose(p[0], p[1], p[2], q[0], q[1], q[2], q[3])
    }

    /** Colour of [led] during the exposure centred on [midNs]; ambiguous across a colour change. */
    private fun colour(led: Int, midNs: Double): Int {
        fun at(t: Double): Int {
            val slot = Math.floorMod(floor((t - beaconStartNs) / slotNs).toLong(), 16L).toInt()
            return if (slot == 0) Cls.GREEN else if (code.isRed(led, slot)) Cls.RED else Cls.BLUE
        }
        val a = at(midNs - exposureNs / 2.0)
        val b = at(midNs + exposureNs / 2.0)
        return if (a == b) a else Cls.AMBIGUOUS
    }

    private fun frame(index: Int, random: Random): FrameObs {
        val tNs = 1_000_000_000L + index * frameNs
        val blobs = ArrayList<Blob>()
        for (led in 0 until leds) {
            if (random.nextInt(50) == 0) continue // now and then a blob is missed
            val point = ledPosition(led)
            // The row decides when the LED is exposed, and the camera has moved by then.
            var mid = tNs + exposureNs / 2.0 + skewNs / 2.0
            var pixel: DoubleArray? = null
            repeat(3) {
                pixel = CameraModel.project(cameraPose(mid), k, point)
                val row = pixel?.get(1) ?: return@repeat
                mid = tNs + exposureNs / 2.0 + skewNs * row / k.height
            }
            val p = pixel ?: continue
            if (p[0] < 0 || p[1] < 0 || p[0] >= k.width || p[1] >= k.height) continue
            blobs.add(
                Blob(
                    (p[0] + random.nextGaussian() * 0.3).toFloat(), (p[1] + random.nextGaussian() * 0.3).toFloat(),
                    12, 255, 0f, 0f, colour(led, mid),
                )
            )
        }
        // ARCore's pose belongs to the middle of the frame's read-out.
        val pose = cameraPose(tNs + exposureNs / 2.0 + skewNs / 2.0)
        return FrameObs(index, tNs, exposureNs, skewNs, true, pose, k, blobs)
    }

    @Test
    fun walkPastTheTreeFindsEveryLedWithinACentimetre() {
        val pipeline = ScanPipeline(leds, 133)
        val random = Random(4)
        var labelled = 0
        for (i in 0 until 600) labelled += pipeline.onFrame(frame(i, random)).count { it >= 0 }
        pipeline.finish()
        val solution = pipeline.solve()

        assertTrue("clock", pipeline.clock.locked)
        assertEquals("clock rate", 1.0001, pipeline.clock.rate, 0.0002)
        assertTrue("live labels: $labelled", labelled > 600 * leds / 2)
        var solved = 0
        var worst = 0.0
        for (led in 0 until leds) {
            val s = solution.leds[led] ?: continue
            solved++
            worst = maxOf(worst, Vec.distance(doubleArrayOf(s.x, s.y, s.z), ledPosition(led)))
        }
        assertTrue("solved $solved of $leds", solved >= leds - 2)
        assertTrue("located ${solution.locatedCount} of $leds", solution.locatedCount >= leds - 4)
        assertTrue("worst error $worst m", worst < 0.01)
    }

    @Test
    fun triangulatorIgnoresStraySightLines() {
        val point = doubleArrayOf(0.2, 0.5, -0.3)
        val random = Random(1)
        val bundle = RayBundle()
        for (i in 0 until 40) {
            val origin = doubleArrayOf(2.0 * sin(i * 0.03), 0.1, 2.0 * cos(i * 0.03))
            val noise = doubleArrayOf(random.nextGaussian() * 0.001, random.nextGaussian() * 0.001, random.nextGaussian() * 0.001)
            bundle.add(origin, Vec.normalize(Vec.add(Vec.sub(point, origin), noise)), i / 20, 30)
        }
        for (i in 0 until 8) {
            val origin = doubleArrayOf(2.0 * sin(i * 0.1), 0.1, 2.0 * cos(i * 0.1))
            bundle.add(origin, Vec.normalize(Vec.sub(doubleArrayOf(0.5, 0.0, 0.4), origin)), 9, 30)
        }
        val solution = Triangulator().solve(bundle)
        assertNotNull(solution)
        assertTrue(Vec.distance(doubleArrayOf(solution!!.x, solution.y, solution.z), point) < 0.005)
        assertEquals(40, solution.rays)
    }

    @Test
    fun triangulatorNeedsSightLinesFromDifferentPlaces() {
        val point = doubleArrayOf(0.0, 0.0, 0.0)
        val bundle = RayBundle()
        for (i in 0 until 30) {
            val origin = doubleArrayOf(0.001 * i, 0.0, 2.0)
            bundle.add(origin, Vec.normalize(Vec.sub(point, origin)), 0, 30)
        }
        assertNull(Triangulator().solve(bundle))
    }
}
