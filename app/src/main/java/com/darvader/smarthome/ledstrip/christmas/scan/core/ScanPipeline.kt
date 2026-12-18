package com.darvader.smarthome.ledstrip.christmas.scan.core

import java.util.Locale

/** Positions found so far, in scan coordinates; null where an LED is not solved. */
class ScanSolution(
    val leds: Array<LedSolution?>,
    /**
     * LEDs whose position is settled. The tree is told to stop blinking them, so they get no
     * further sightings; the ones still blinking are the ones left to find.
     */
    val located: BooleanArray,
    /** LEDs that were identified at least once, solved or not. */
    val identified: Int,
    val rays: Int,
) {
    val solved: Int get() = leds.count { it != null && !it.weak }
    val locatedCount: Int get() = located.count { it }
}

/**
 * The whole scan: frames in, LED positions out.
 *
 * It can run for as long as it takes to find every LED: a track is turned into sight lines when
 * it ends and then forgotten, the sight lines per LED are capped, and only LEDs with new sight
 * lines are solved again. [onFrame] is cheap and meant for the camera thread; [solve] may run on
 * another thread at any time.
 *
 * The LEDs sit on one strip, so an LED cannot be further from its neighbours on the strip than
 * the wire between them. That is used three ways: an LED whose neighbours are known is expected
 * near them, so a short glimpse whose colours fit is enough to recognise it; a position that
 * agrees with the neighbours is accepted on less evidence; and a position that contradicts them
 * is thrown out again, even after it was settled.
 */
class ScanPipeline(val numLeds: Int, slotMs: Int) {
    val code = BeaconCode(numLeds)
    val clock = BeaconClock(slotMs)
    val tracker = BlobTracker()
    val triangulator = Triangulator()
    /** Dimmer blobs are glints on needles and ornaments, not LEDs, and are not followed. */
    var minPeak = 200
    /**
     * The image is read out row by row over about 27 ms while the phone keeps moving, so each blob
     * gets the pose of the moment its own row was exposed, interpolated between frames. A frame's
     * pose is taken to be valid when its middle row is exposed, plus [poseTimeNs]; recordings
     * agree best with that.
     */
    var poseTimeNs = 0L
    var rollingShutter = true
    /** Keeps every ended track for [decodeAll]. For diagnosis only: it grows without bound. */
    var keepTracks = false
    /** Whether LEDs may be recognised from a short glimpse near where their neighbours put them. */
    var useNeighbours = true

    /** Pose and timing of every frame; the blobs are not kept. */
    private val frames = ArrayList<FrameObs>()
    private val liveDecoder = TrackDecoder(code, clock)
    private val solveDecoder = TrackDecoder(code, clock)
    private val everSeen = BooleanArray(numLeds)
    private val bundles = arrayOfNulls<RayBundle>(numLeds)
    private val changed = BooleanArray(numLeds)
    private val solutions = arrayOfNulls<LedSolution>(numLeds)
    private val located = BooleanArray(numLeds)
    private val rejects = arrayOfNulls<String>(numLeds)
    private val kept = ArrayList<Track.Samples>()

    // Where each LED that is not located yet is expected from its neighbours: a point and how far
    // from it the LED can be. A radius of 0 means there is no expectation.
    private val expected = DoubleArray(numLeds * 3)
    private val expectedRadius = DoubleArray(numLeds)
    private var hinted = IntArray(0)
    private val nearby = IntArray(numLeds)
    private var pitch = Double.NaN

    // Counters for the report.
    private var glimpses = 0
    private var revoked = 0

    /** LEDs identified at least once. */
    @Volatile
    var liveIdentified = 0
        private set

    val frameCount: Int @Synchronized get() = frames.size

    /** Takes one frame and returns, for each of its blobs, the LED it shows or -1. */
    @Synchronized
    fun onFrame(input: FrameObs): IntArray {
        val index = frames.size
        val bright = input.blobs.filter { it.peak >= minPeak }
        val frame = if (bright.size == input.blobs.size) input else
            FrameObs(input.index, input.tNs, input.exposureNs, input.skewNs, input.tracking, input.pose, input.intrinsics, bright)
        frames.add(FrameObs(input.index, input.tNs, input.exposureNs, input.skewNs, input.tracking, input.pose, input.intrinsics, emptyList()))
        clock.add(frame)
        val owner = tracker.update(index, frame)
        absorbFinished()
        if (index % LIVE_DECODE_EVERY == 0 && clock.locked) {
            for (t in tracker.active) {
                if (t.size < LIVE_MIN_SAMPLES) continue
                val samples = t.samples()
                val segments = liveDecoder.decode(samples, frames)
                val last = segments.lastOrNull()
                t.led = if (last != null && last.to == samples.size) last.led else -1
                for (s in segments) seen(s.led)
            }
        }
        if (bright.size == input.blobs.size) return IntArray(owner.size) { owner[it]?.led ?: -1 }
        val result = IntArray(input.blobs.size) { -1 }
        var j = 0
        for (i in input.blobs.indices) if (input.blobs[i].peak >= minPeak) result[i] = owner[j++]?.led ?: -1
        return result
    }

    private fun seen(led: Int) {
        if (!everSeen[led]) {
            everSeen[led] = true
            liveIdentified++
        }
    }

    /** Turns the tracks that have just ended into sight lines and forgets them. */
    private fun absorbFinished() {
        if (tracker.finished.isEmpty()) return
        for (t in tracker.finished) {
            val samples = t.samples()
            if (keepTracks) kept.add(samples)
            if (!clock.locked) continue
            for (s in identify(liveDecoder, samples)) {
                seen(s.led)
                if (located[s.led]) continue
                val bundle = bundles[s.led] ?: RayBundle(MAX_RAYS).also { bundles[s.led] = it }
                addRays(bundle, samples, s)
                changed[s.led] = true
            }
        }
        tracker.finished.clear()
    }

    /**
     * The LEDs a track shows. Normally its colour sequence says so by itself. A track too short
     * for that can still be recognised when it lies where a missing LED is expected from its
     * neighbours, and its colours fit that LED and no other LED expected there.
     */
    private fun identify(decoder: TrackDecoder, t: Track.Samples): List<Segment> {
        val segments = decoder.decode(t, frames)
        if (segments.isNotEmpty() || !useNeighbours || hinted.isEmpty() || t.size < GLIMPSE_MIN_SAMPLES) return segments
        var count = 0
        val probes = intArrayOf(0, t.size / 2, t.size - 1)
        val rays = Array(probes.size) { k ->
            val f = frames[t.frame[probes[k]]]
            CameraModel.worldRay(poseOf(t.frame[probes[k]], t.v[probes[k]]), f.intrinsics, t.u[probes[k]].toDouble(), t.v[probes[k]].toDouble())
        }
        for (led in hinted) {
            if (located[led]) continue
            var near = true
            for (ray in rays) {
                val px = expected[led * 3] - ray.first[0]
                val py = expected[led * 3 + 1] - ray.first[1]
                val pz = expected[led * 3 + 2] - ray.first[2]
                val along = px * ray.second[0] + py * ray.second[1] + pz * ray.second[2]
                val off2 = px * px + py * py + pz * pz - along * along
                if (along <= 0.0 || off2 > expectedRadius[led] * expectedRadius[led]) {
                    near = false
                    break
                }
            }
            if (near) nearby[count++] = led
        }
        if (count == 0) return segments
        val glimpse = decoder.assist(t, frames, nearby, count, GLIMPSE_MIN_SLOTS) ?: return segments
        glimpses++
        return listOf(glimpse)
    }

    private fun addRays(bundle: RayBundle, t: Track.Samples, s: Segment) {
        for (i in s.from until s.to) {
            if (t.cls[i].toInt() == Cls.AMBIGUOUS || !s.contains(i)) continue
            val f = frames[t.frame[i]]
            val ray = CameraModel.worldRay(poseOf(t.frame[i], t.v[i]), f.intrinsics, t.u[i].toDouble(), t.v[i].toDouble())
            bundle.add(ray.first, ray.second, t.id, s.matched)
        }
    }

    /** Ends all tracks; call when the last frame is in, before the final [solve]. */
    @Synchronized
    fun finish() {
        tracker.endAll()
        absorbFinished()
    }

    /** Where the camera was on the first tracked frame, in scan coordinates. */
    @Synchronized
    fun firstPosition(): DoubleArray? = frames.firstOrNull { it.tracking }?.pose?.position()

    /** Every identified stretch of every track; needs [keepTracks]. For diagnosis. */
    @Synchronized
    fun decodeAll(): List<Pair<Track.Samples, List<Segment>>> {
        val tracks = ArrayList(kept)
        for (t in tracker.active) if (t.size >= tracker.minKeep) tracks.add(t.samples())
        return tracks.map { Pair(it, solveDecoder.decode(it, frames)) }
    }

    /** Camera pose at the moment the row of a blob at image row [v] of frame [index] was exposed. */
    private fun poseOf(index: Int, v: Float): Pose {
        val f = frames[index]
        if (!rollingShutter) return f.pose
        val dt = (f.skewNs * (v / f.intrinsics.height - 0.5f)).toLong() - poseTimeNs
        val other = if (dt >= 0) index + 1 else index - 1
        if (other < 0 || other >= frames.size) return f.pose
        val g = frames[other]
        val span = g.tNs - f.tNs
        if (!g.tracking || span == 0L || span > MAX_FRAME_GAP_NS || span < -MAX_FRAME_GAP_NS) return f.pose
        return Pose.interpolate(f.pose, g.pose, (dt.toDouble() / span).coerceIn(0.0, 1.5))
    }

    /**
     * The sight lines that need solving: those of LEDs that got new ones since the last call,
     * together with what the tracks still running have seen. With [all], every identified LED.
     */
    @Synchronized
    private fun pending(all: Boolean): HashMap<Int, RayBundle> {
        val work = HashMap<Int, RayBundle>()
        for (led in 0 until numLeds) {
            val bundle = bundles[led] ?: continue
            if (all || changed[led]) work[led] = bundle.copy()
            changed[led] = false
        }
        if (clock.locked) {
            for (t in tracker.active) {
                if (t.size < GLIMPSE_MIN_SAMPLES) continue
                val samples = t.samples()
                for (s in identify(solveDecoder, samples)) {
                    if (located[s.led]) continue
                    val bundle = work[s.led] ?: (bundles[s.led]?.copy() ?: RayBundle()).also { work[s.led] = it }
                    addRays(bundle, samples, s)
                }
            }
        }
        return work
    }

    /** All sight lines of every identified LED; null where an LED was never identified. */
    fun collectRays(): Array<RayBundle?> {
        val work = pending(true)
        return Array(numLeds) { work[it] }
    }

    /** Solves the LEDs that have new sight lines and returns the positions of all of them. */
    fun solve(): ScanSolution {
        val work = pending(false)
        val solved = HashMap<Int, LedSolution?>()
        val why = HashMap<Int, String>()
        for ((led, bundle) in work) {
            val solution = triangulator.solve(bundle)
            solved[led] = solution
            why[led] = if (solution == null) "${triangulator.lastReject} (${bundle.size} sight lines)" else ""
        }
        return store(solved, why)
    }

    @Synchronized
    private fun store(solved: Map<Int, LedSolution?>, why: Map<Int, String>): ScanSolution {
        for ((led, solution) in solved) {
            if (located[led]) continue
            solutions[led] = solution
            rejects[led] = why[led]
        }
        settle()
        var identified = 0
        var rays = 0
        for (led in 0 until numLeds) {
            val bundle = bundles[led]
            if (bundle != null) rays += bundle.size
            if (everSeen[led]) identified++
        }
        updateDepth()
        return ScanSolution(solutions.copyOf(), located.copyOf(), identified, rays)
    }

    /** How many known neighbours on the strip a position agrees with, and how many it contradicts. */
    private fun votes(i: Int, s: LedSolution, out: IntArray) {
        out[0] = 0
        out[1] = 0
        for (j in maxOf(0, i - NEIGHBOUR_REACH)..minOf(numLeds - 1, i + NEIGHBOUR_REACH)) {
            val n = solutions[j]
            if (j == i || n == null || (n.weak && !located[j])) continue
            if (distance(s, n) <= pitch * WIRE_SLACK * Math.abs(i - j) + WIRE_SLACK_M) out[0]++ else out[1]++
        }
    }

    /**
     * Decides which LEDs are located, takes that back where the neighbours contradict it, and
     * works out where the LEDs still missing are expected.
     */
    private fun settle() {
        val steps = ArrayList<Double>()
        for (i in 0 until numLeds - 1) {
            val a = solutions[i]
            val b = solutions[i + 1]
            if (a != null && b != null && !a.weak && !b.weak) steps.add(distance(a, b))
        }
        steps.sort()
        // The wire length: most neighbours are nearly that far apart, a few measurements are off.
        pitch = if (steps.size >= MIN_STEPS) steps[((steps.size - 1) * 0.75).toInt()] else Double.NaN
        val vote = IntArray(2)

        if (!pitch.isNaN()) {
            // A settled LED that most of its neighbours contradict was put in the wrong place
            // (a reflection, a mix-up): it starts blinking again and is measured afresh.
            val wrong = ArrayList<Int>()
            for (i in 0 until numLeds) {
                val s = solutions[i]
                if (!located[i] || s == null) continue
                votes(i, s, vote)
                if (vote[1] >= 2 && vote[1] > vote[0]) wrong.add(i)
            }
            for (i in wrong) {
                located[i] = false
                solutions[i] = null
                bundles[i] = null
                rejects[i] = "taken back: contradicts its neighbours"
                revoked++
            }
        }

        for (i in 0 until numLeds) {
            val s = solutions[i]
            if (located[i] || s == null) continue
            val wide = s.rays >= LOCATED_RAYS && s.baselineDeg >= LOCATED_BASELINE_DEG
            val long = s.rays >= LOCATED_RAYS_NARROW && s.baselineDeg >= LOCATED_BASELINE_NARROW_DEG
            var accept = !s.weak && (wide || long)
            if (!pitch.isNaN()) {
                votes(i, s, vote)
                if (vote[1] > vote[0]) {
                    rejects[i] = "not settled: contradicts its neighbours"
                    continue
                }
                // Neighbours that agree stand in for a second look and a wider view.
                if (vote[0] >= 1 && vote[1] == 0 && s.rays >= VOUCHED_RAYS && s.baselineDeg >= VOUCHED_BASELINE_DEG) accept = true
            }
            if (!accept) continue
            located[i] = true
            bundles[i] = null // no more sight lines will come: the LED stops blinking
            rejects[i] = ""
        }
        expectMissing()
    }

    /** For every LED that is not located: where its located neighbours say it must be. */
    private fun expectMissing() {
        val list = ArrayList<Int>()
        java.util.Arrays.fill(expectedRadius, 0.0)
        if (!pitch.isNaN()) {
            for (i in 0 until numLeds) {
                if (located[i]) continue
                var below = -1
                var above = -1
                for (j in i - 1 downTo maxOf(0, i - HINT_REACH)) if (located[j]) { below = j; break }
                for (j in i + 1..minOf(numLeds - 1, i + HINT_REACH)) if (located[j]) { above = j; break }
                val a = if (below >= 0) solutions[below] else null
                val b = if (above >= 0) solutions[above] else null
                if (a != null && b != null) {
                    val t = (i - below).toDouble() / (above - below)
                    expected[i * 3] = a.x + t * (b.x - a.x)
                    expected[i * 3 + 1] = a.y + t * (b.y - a.y)
                    expected[i * 3 + 2] = a.z + t * (b.z - a.z)
                    expectedRadius[i] = pitch * minOf(i - below, above - i) + HINT_SLACK_M
                } else {
                    val n = a ?: b ?: continue
                    val steps = if (a != null) i - below else above - i
                    if (steps > 2) continue
                    expected[i * 3] = n.x
                    expected[i * 3 + 1] = n.y
                    expected[i * 3 + 2] = n.z
                    expectedRadius[i] = pitch * steps + HINT_SLACK_M
                }
                list.add(i)
            }
        }
        hinted = list.toIntArray()
    }

    private fun distance(a: LedSolution, b: LedSolution): Double =
        Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z))

    /** Tells the tracker how far away the lights really are, once enough of them are known. */
    private fun updateDepth() {
        val camera = frames.lastOrNull()?.pose?.position() ?: return
        val distances = ArrayList<Double>()
        for (led in solutions) if (led != null) distances.add(Vec.distance(camera, doubleArrayOf(led.x, led.y, led.z)))
        if (distances.size < 20) return
        distances.sort()
        tracker.sceneDepth = distances[distances.size / 2].coerceIn(0.3, 6.0)
    }

    /**
     * What the scan knows about every LED, as text: for finding out afterwards why an LED was
     * not found. One line per LED.
     */
    @Synchronized
    fun report(): String {
        val out = StringBuilder()
        val seconds = if (frames.size > 1) (frames.last().tNs - frames.first().tNs) / 1e9 else 0.0
        out.append(String.format(Locale.US, "frames %d, %.0f s, clock locked %b on %d green slots, rate %.6f\n",
            frames.size, seconds, clock.locked, clock.cyclesUsed, clock.rate))
        out.append(String.format(Locale.US, "last green slot seen %.1f s before the end\n", clock.secondsSinceGreen(frames.lastOrNull()?.tNs ?: 0L)))
        out.append(String.format(Locale.US, "wire between neighbours %.0f mm, located %d of %d, recognised by neighbours %d times, taken back %d\n",
            pitch * 1000, located.count { it }, numLeds, glimpses, revoked))
        out.append("led state x y z sightlines agreeing tracks baselineDeg rmsDeg waiting expectedWithinMm note\n")
        for (i in 0 until numLeds) {
            val s = solutions[i]
            val state = when {
                located[i] -> "located"
                s != null && s.weak -> "weak"
                s != null -> "solved"
                everSeen[i] -> "seen"
                else -> "never"
            }
            out.append(i).append(' ').append(state)
            if (s != null) {
                out.append(String.format(Locale.US, " %.3f %.3f %.3f %d %d %d %.1f %.3f", s.x, s.y, s.z, s.total, s.rays, s.tracks, s.baselineDeg, s.rmsDeg))
            } else {
                out.append(" - - - - - - - -")
            }
            out.append(' ').append(bundles[i]?.size ?: 0)
            out.append(' ').append(if (expectedRadius[i] > 0.0) (expectedRadius[i] * 1000).toInt().toString() else "-")
            out.append(' ').append(rejects[i].orEmpty()).append('\n')
        }
        return out.toString()
    }

    private companion object {
        const val LIVE_DECODE_EVERY = 5
        const val LIVE_MIN_SAMPLES = 40
        const val MAX_FRAME_GAP_NS = 100_000_000L
        /** Sight lines kept per LED. */
        const val MAX_RAYS = 600

        // An LED is located when seen from positions this far apart (as seen from the LED) ...
        const val LOCATED_RAYS = 40
        const val LOCATED_BASELINE_DEG = 20.0
        // ... or, for an LED that can only be seen through a gap, long enough from a narrower range ...
        const val LOCATED_RAYS_NARROW = 150
        const val LOCATED_BASELINE_NARROW_DEG = 8.0
        // ... or on less, when its neighbours on the strip agree with where it is.
        const val VOUCHED_RAYS = 20
        const val VOUCHED_BASELINE_DEG = 10.0

        const val NEIGHBOUR_REACH = 3
        const val MIN_STEPS = 20
        /** Neighbours cannot be further apart than the wire between them, with slack for noise. */
        const val WIRE_SLACK = 1.4
        const val WIRE_SLACK_M = 0.04

        // Recognising an LED by a glimpse: how far along the strip a located neighbour may be, how
        // much room around the expected place, and how many colours of the glimpse must fit.
        const val HINT_REACH = 4
        const val HINT_SLACK_M = 0.05
        const val GLIMPSE_MIN_SAMPLES = 24
        const val GLIMPSE_MIN_SLOTS = 7
    }
}
