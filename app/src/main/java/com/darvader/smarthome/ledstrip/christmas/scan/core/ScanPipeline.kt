package com.darvader.smarthome.ledstrip.christmas.scan.core

/** Positions found so far, in scan coordinates; null where an LED is not solved. */
class ScanSolution(
    val leds: Array<LedSolution?>,
    /** LEDs that were identified at least once, solved or not. */
    val identified: Int,
    val tracks: Int,
    val segments: Int,
    val rays: Int,
) {
    val solved: Int get() = leds.count { it != null && !it.weak }
}

/**
 * The whole scan: frames in, LED positions out. [onFrame] is cheap and meant for the camera
 * thread; [solve] recomputes everything from the tracks collected so far and may run on another
 * thread at any time.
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
    private val frames = ArrayList<FrameObs>()
    private val liveDecoder = TrackDecoder(code, clock)
    private val everSeen = BooleanArray(numLeds)

    /** LEDs identified at least once by the live decoder. */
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
        frames.add(frame)
        clock.add(frame)
        val owner = tracker.update(index, frame)
        if (index % LIVE_DECODE_EVERY == 0 && clock.locked) {
            for (t in tracker.active) {
                if (t.size < LIVE_MIN_SAMPLES) continue
                val samples = t.samples()
                val segments = liveDecoder.decode(samples, frames)
                val last = segments.lastOrNull()
                t.led = if (last != null && last.to == samples.size) last.led else -1
                for (s in segments) {
                    if (!everSeen[s.led]) {
                        everSeen[s.led] = true
                        liveIdentified++
                    }
                }
            }
        }
        if (bright.size == input.blobs.size) return IntArray(owner.size) { owner[it]?.led ?: -1 }
        val result = IntArray(input.blobs.size) { -1 }
        var j = 0
        for (i in input.blobs.indices) if (input.blobs[i].peak >= minPeak) result[i] = owner[j++]?.led ?: -1
        return result
    }

    /** Ends all tracks; call when the last frame is in, before the final [solve]. */
    @Synchronized
    fun finish() {
        tracker.endAll()
    }

    /** Where the camera was on the first tracked frame, in scan coordinates. */
    @Synchronized
    fun firstPosition(): DoubleArray? = frames.firstOrNull { it.tracking }?.pose?.position()

    @Synchronized
    private fun lastPosition(): DoubleArray? = frames.lastOrNull()?.pose?.position()

    @Synchronized
    private fun snapshot(): Pair<List<FrameObs>, List<Track.Samples>> {
        val tracks = ArrayList<Track.Samples>(tracker.finished.size + tracker.active.size)
        for (t in tracker.finished) tracks.add(t.samples())
        for (t in tracker.active) if (t.size >= tracker.minKeep) tracks.add(t.samples())
        return Pair(ArrayList(frames), tracks)
    }

    /** Every identified stretch of every track, for diagnosis. */
    fun decodeAll(): List<Pair<Track.Samples, List<Segment>>> {
        val (frameList, tracks) = snapshot()
        val decoder = TrackDecoder(code, clock)
        decoder.guardNs = liveDecoder.guardNs
        decoder.minKnown = liveDecoder.minKnown
        return tracks.map { Pair(it, decoder.decode(it, frameList)) }
    }

    /** Camera pose at the moment the row of a blob at image row [v] of frame [index] was exposed. */
    private fun poseOf(frameList: List<FrameObs>, index: Int, v: Float): Pose {
        val f = frameList[index]
        if (!rollingShutter) return f.pose
        val dt = (f.skewNs * (v / f.intrinsics.height - 0.5f)).toLong() - poseTimeNs
        val other = if (dt >= 0) index + 1 else index - 1
        if (other < 0 || other >= frameList.size) return f.pose
        val g = frameList[other]
        val span = g.tNs - f.tNs
        if (!g.tracking || span == 0L || span > MAX_FRAME_GAP_NS || span < -MAX_FRAME_GAP_NS) return f.pose
        return Pose.interpolate(f.pose, g.pose, (dt.toDouble() / span).coerceIn(0.0, 1.5))
    }

    /** All sight lines of every identified LED; null where an LED was never identified. */
    fun collectRays(): Triple<Array<RayBundle?>, Int, Int> {
        val (frameList, tracks) = snapshot()
        val decoder = TrackDecoder(code, clock)
        decoder.guardNs = liveDecoder.guardNs
        decoder.minKnown = liveDecoder.minKnown
        val bundles = arrayOfNulls<RayBundle>(numLeds)
        var segmentCount = 0
        for (t in tracks) {
            for (s in decoder.decode(t, frameList)) {
                segmentCount++
                val bundle = bundles[s.led] ?: RayBundle().also { bundles[s.led] = it }
                for (i in s.from until s.to) {
                    if (t.cls[i].toInt() == Cls.AMBIGUOUS || !s.contains(i)) continue
                    val f = frameList[t.frame[i]]
                    val ray = CameraModel.worldRay(poseOf(frameList, t.frame[i], t.v[i]), f.intrinsics, t.u[i].toDouble(), t.v[i].toDouble())
                    bundle.add(ray.first, ray.second, t.id, s.matched)
                }
            }
        }
        return Triple(bundles, tracks.size, segmentCount)
    }

    fun solve(): ScanSolution {
        val (bundles, trackCount, segmentCount) = collectRays()
        val leds = arrayOfNulls<LedSolution>(numLeds)
        var identified = 0
        var rayCount = 0
        for (i in 0 until numLeds) {
            val bundle = bundles[i] ?: continue
            identified++
            rayCount += bundle.size
            leds[i] = triangulator.solve(bundle)
        }
        updateDepth(leds)
        return ScanSolution(leds, identified, trackCount, segmentCount, rayCount)
    }

    /** Tells the tracker how far away the lights really are, once enough of them are known. */
    private fun updateDepth(leds: Array<LedSolution?>) {
        val camera = lastPosition() ?: return
        val distances = ArrayList<Double>()
        for (led in leds) if (led != null) distances.add(Vec.distance(camera, doubleArrayOf(led.x, led.y, led.z)))
        if (distances.size < 20) return
        distances.sort()
        tracker.sceneDepth = distances[distances.size / 2].coerceIn(0.3, 6.0)
    }

    private companion object {
        const val LIVE_DECODE_EVERY = 5
        const val LIVE_MIN_SAMPLES = 40
        const val MAX_FRAME_GAP_NS = 100_000_000L
    }
}
