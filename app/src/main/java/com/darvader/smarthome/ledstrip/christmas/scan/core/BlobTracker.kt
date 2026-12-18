package com.darvader.smarthome.ledstrip.christmas.scan.core

/** The blobs of one light source followed through consecutive frames. */
class Track(val id: Int) {
    var size = 0
        private set
    var frame = IntArray(16)
        private set
    var u = FloatArray(16)
        private set
    var v = FloatArray(16)
        private set
    var cls = ByteArray(16)
        private set

    /** LED this track currently shows according to the live decoder, or -1. */
    @Volatile
    var led = -1

    internal var lastFrame = 0
    internal var wx = 0.0
    internal var wy = 0.0
    internal var wz = 0.0
    internal var resU = 0.0
    internal var resV = 0.0

    private var coloured = false

    internal fun add(frameIndex: Int, blob: Blob) {
        // A light that never shows a colour is not blinking the beacon (a lamp, a reflection, an
        // LED that is already located): it is followed, so nothing else takes its blob, but
        // not remembered.
        if (blob.cls != Cls.AMBIGUOUS) coloured = true
        if (!coloured && size >= COLOURLESS_SAMPLES) {
            lastFrame = frameIndex
            return
        }
        if (size == frame.size) {
            val n = size * 2
            frame = frame.copyOf(n)
            u = u.copyOf(n)
            v = v.copyOf(n)
            cls = cls.copyOf(n)
        }
        frame[size] = frameIndex
        u[size] = blob.u
        v[size] = blob.v
        cls[size] = blob.cls.toByte()
        size++
        lastFrame = frameIndex
    }

    /** A consistent view of the samples so far; the arrays are never modified below [Samples.size]. */
    fun samples() = Samples(id, size, frame, u, v, cls)

    private companion object {
        const val COLOURLESS_SAMPLES = 8
    }

    class Samples(val id: Int, val size: Int, val frame: IntArray, val u: FloatArray, val v: FloatArray, val cls: ByteArray)
}

/**
 * Follows blobs from frame to frame. A track is predicted into the new frame with the full camera
 * motion (its last pixel pushed out to an assumed depth) plus what the prediction was off by last
 * time; then tracks and blobs are paired nearest first.
 */
class BlobTracker {
    var gatePx = 16.0
    var gatePerMissedPx = 5.0
    var maxMissed = 4
    /** Shorter tracks are forgotten when they end. */
    var minKeep = 20
    /** Assumed distance from the camera to the lights, metres. */
    @Volatile
    var sceneDepth = 1.5

    val active = ArrayList<Track>()
    val finished = ArrayList<Track>()
    private var nextId = 0

    private var pairs = LongArray(1024)
    private var baseU = DoubleArray(256)
    private var baseV = DoubleArray(256)
    private var taken = BooleanArray(256)

    /** Returns, for every blob of [frame], the track it now belongs to. */
    fun update(index: Int, frame: FrameObs): Array<Track?> {
        val blobs = frame.blobs
        val owner = arrayOfNulls<Track>(blobs.size)
        if (!frame.tracking) {
            endAll()
            return owner
        }
        val n = active.size
        if (baseU.size < n) {
            baseU = DoubleArray(n * 2)
            baseV = DoubleArray(n * 2)
            taken = BooleanArray(n * 2)
        }
        var pairCount = 0
        val k = frame.intrinsics
        val world = DoubleArray(3)
        for (i in 0 until n) {
            val t = active[i]
            taken[i] = false
            world[0] = t.wx
            world[1] = t.wy
            world[2] = t.wz
            val p = CameraModel.project(frame.pose, k, world)
            if (p == null) {
                baseU[i] = Double.NaN
                continue
            }
            baseU[i] = p[0]
            baseV[i] = p[1]
            val steps = index - t.lastFrame
            val pu = p[0] + t.resU * steps
            val pv = p[1] + t.resV * steps
            val gate = gatePx + gatePerMissedPx * (steps - 1)
            val gate2 = gate * gate
            for (j in blobs.indices) {
                val du = blobs[j].u - pu
                if (du > gate || du < -gate) continue
                val dv = blobs[j].v - pv
                val d2 = du * du + dv * dv
                if (d2 > gate2) continue
                if (pairCount == pairs.size) pairs = pairs.copyOf(pairCount * 2)
                pairs[pairCount++] = ((d2 * 16).toLong() shl 40) or (i.toLong() shl 20) or j.toLong()
            }
        }
        java.util.Arrays.sort(pairs, 0, pairCount)
        for (q in 0 until pairCount) {
            val i = ((pairs[q] shr 20) and 0xFFFFF).toInt()
            val j = (pairs[q] and 0xFFFFF).toInt()
            if (taken[i] || owner[j] != null) continue
            taken[i] = true
            val t = active[i]
            val steps = index - t.lastFrame
            val ru = (blobs[j].u - baseU[i]) / steps
            val rv = (blobs[j].v - baseV[i]) / steps
            if (t.size == 1) {
                t.resU = ru
                t.resV = rv
            } else {
                t.resU = 0.5 * t.resU + 0.5 * ru
                t.resV = 0.5 * t.resV + 0.5 * rv
            }
            attach(t, index, frame, blobs[j])
            owner[j] = t
        }
        // Tracks without a blob: keep predicting for a few frames, then end them.
        var kept = 0
        for (i in 0 until n) {
            val t = active[i]
            val lost = !taken[i] && (baseU[i].isNaN() || index - t.lastFrame >= maxMissed ||
                baseU[i] < -MARGIN || baseU[i] > k.width + MARGIN || baseV[i] < -MARGIN || baseV[i] > k.height + MARGIN)
            if (lost) end(t) else active[kept++] = t
        }
        while (active.size > kept) active.removeAt(active.size - 1)
        for (j in blobs.indices) {
            if (owner[j] != null) continue
            val t = Track(nextId++)
            attach(t, index, frame, blobs[j])
            active.add(t)
            owner[j] = t
        }
        return owner
    }

    private fun attach(t: Track, index: Int, frame: FrameObs, blob: Blob) {
        t.add(index, blob)
        val ray = CameraModel.worldRay(frame.pose, frame.intrinsics, blob.u.toDouble(), blob.v.toDouble())
        val depth = sceneDepth
        t.wx = ray.first[0] + ray.second[0] * depth
        t.wy = ray.first[1] + ray.second[1] * depth
        t.wz = ray.first[2] + ray.second[2] * depth
    }

    private fun end(t: Track) {
        if (t.size >= minKeep) finished.add(t)
    }

    fun endAll() {
        for (t in active) end(t)
        active.clear()
    }

    private companion object {
        const val MARGIN = 60.0
    }
}
