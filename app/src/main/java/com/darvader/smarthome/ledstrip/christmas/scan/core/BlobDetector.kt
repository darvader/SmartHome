package com.darvader.smarthome.ledstrip.christmas.scan.core

/**
 * Finds the LEDs of the scan beacon in a YUV 4:2:0 image: small spots that are much brighter than
 * their surroundings. Works on the half-resolution chroma planes.
 *
 * An over-exposed LED is a white core with a coloured ring around it, so brightness and colour are
 * taken from different samples: a spot is every connected sample that stands out from the local
 * background, its position is the centre of its brightest part (the core), and its colour is the
 * average colour of the core, where the white middle counts for nothing and the ring decides.
 * The dimmer glow further out is left out of the colour, because there the light of the whole
 * tree, which tints the room, mixes in. Spots whose cores are separate (two LEDs with touching
 * halos) are reported separately. A spot without a clear colour is reported as ambiguous.
 *
 * "Bright" means the strongest of the red, green and blue channels, not luma: a pure red or blue
 * light has a low luma however bright it is.
 *
 * Not thread safe; use one instance per thread.
 */
class BlobDetector(
    /** Minimum average chroma (0..127) of the core of a spot. */
    var chromaThreshold: Int = 6,
    /** Minimum brightness of the strongest colour channel (0..255). */
    var valueThreshold: Int = 110,
    /** How much brighter than the local background a sample must be. */
    var contrast: Int = 50,
    /** Blob size limits in chroma samples (one sample covers 2 x 2 pixels). */
    var minArea: Int = 2,
    var maxArea: Int = 700,
) {
    /** What red, blue and green look like to this camera in this light; adapts while scanning. */
    val colours = ColourModel()

    private var value = ByteArray(0)
    private var mask = ByteArray(0)
    private var queue = IntArray(0)
    private var subQueue = IntArray(0)
    private var histogram = IntArray(0)
    private var threshold = IntArray(0)

    private val subX = DoubleArray(MAX_SUB)
    private val subY = DoubleArray(MAX_SUB)
    private val subArea = IntArray(MAX_SUB)
    private val subPeak = IntArray(MAX_SUB)
    private val subU = LongArray(MAX_SUB)
    private val subV = LongArray(MAX_SUB)

    /**
     * [y] is the luma plane, width x height, rows packed without padding. [u] and [v] are the
     * chroma planes, (width / 2) x (height / 2), packed the same way.
     */
    fun detect(y: ByteArray, u: ByteArray, v: ByteArray, width: Int, height: Int, out: MutableList<Blob>) {
        out.clear()
        val cw = width / 2
        val ch = height / 2
        val n = cw * ch
        if (mask.size < n) {
            mask = ByteArray(n)
            value = ByteArray(n)
            queue = IntArray(n)
            subQueue = IntArray(n)
        }
        val bw = (cw + BLOCK - 1) / BLOCK
        val bh = (ch + BLOCK - 1) / BLOCK
        if (histogram.size < bw * bh * BINS) {
            histogram = IntArray(bw * bh * BINS)
            threshold = IntArray(bw * bh)
        }
        java.util.Arrays.fill(histogram, 0, bw * bh * BINS, 0)

        // Local background: the median brightness of each block, from every fourth sample.
        var cy = 0
        while (cy < ch) {
            val row = cy * cw
            val lumaRow = (cy * 2) * width
            val blockRow = (cy shr BLOCK_SHIFT) * bw
            var cx = 0
            while (cx < cw) {
                val du = (u[row + cx].toInt() and 0xFF) - 128
                val dv = (v[row + cx].toInt() and 0xFF) - 128
                val luma = y[lumaRow + cx * 2].toInt() and 0xFF
                val red = luma + ((359 * dv) shr 8)
                val blue = luma + ((454 * du) shr 8)
                val green = luma - ((88 * du + 183 * dv) shr 8)
                var value = if (red > blue) red else blue
                if (green > value) value = green
                if (value > 255) value = 255
                histogram[(blockRow + (cx shr BLOCK_SHIFT)) * BINS + (value shr BIN_SHIFT)]++
                cx += 4
            }
            cy += 4
        }
        for (b in 0 until bw * bh) {
            var total = 0
            for (k in 0 until BINS) total += histogram[b * BINS + k]
            var seen = 0
            var bin = 0
            while (bin < BINS - 1) {
                seen += histogram[b * BINS + bin]
                if (seen * 2 >= total) break
                bin++
            }
            threshold[b] = maxOf(valueThreshold, ((bin + 1) shl BIN_SHIFT) + contrast)
        }

        // Brightness of every sample (the brightest of its 2 x 2 pixels) against the background.
        val value = this.value
        val mask = this.mask
        for (row in 0 until ch) {
            val base = row * cw
            val lumaRow = (row * 2) * width
            val blockRow = (row shr BLOCK_SHIFT) * bw
            var cx = 0
            while (cx < cw) {
                val limit = threshold[blockRow + (cx shr BLOCK_SHIFT)]
                val end = minOf(cw, ((cx shr BLOCK_SHIFT) + 1) shl BLOCK_SHIFT)
                while (cx < end) {
                    val i = lumaRow + cx * 2
                    var luma = y[i].toInt() and 0xFF
                    val l1 = y[i + 1].toInt() and 0xFF
                    if (l1 > luma) luma = l1
                    val l2 = y[i + width].toInt() and 0xFF
                    if (l2 > luma) luma = l2
                    val l3 = y[i + width + 1].toInt() and 0xFF
                    if (l3 > luma) luma = l3
                    val du = (u[base + cx].toInt() and 0xFF) - 128
                    val dv = (v[base + cx].toInt() and 0xFF) - 128
                    val red = luma + ((359 * dv) shr 8)
                    val blue = luma + ((454 * du) shr 8)
                    val green = luma - ((88 * du + 183 * dv) shr 8)
                    var strongest = if (red > blue) red else blue
                    if (green > strongest) strongest = green
                    if (strongest >= limit) {
                        value[base + cx] = (if (strongest > 255) 255 else strongest).toByte()
                        mask[base + cx] = 1
                    } else {
                        mask[base + cx] = 0
                    }
                    cx++
                }
            }
        }

        // mask: 1 = stands out, 2 = collected into the current spot, 3 = part of a bright core
        for (start in 0 until n) {
            if (mask[start] != 1.toByte()) continue
            var count = 0
            var head = 0
            queue[count++] = start
            mask[start] = 2
            var peak = 0
            while (head < count) {
                val p = queue[head++]
                val value = value[p].toInt() and 0xFF
                if (value > peak) peak = value
                val px = p % cw
                val py = p / cw
                for (ny in py - 1..py + 1) {
                    if (ny < 0 || ny >= ch) continue
                    for (nx in px - 1..px + 1) {
                        if (nx < 0 || nx >= cw) continue
                        val q = ny * cw + nx
                        if (mask[q] == 1.toByte()) {
                            mask[q] = 2
                            queue[count++] = q
                        }
                    }
                }
            }
            if (count < minArea || count > maxArea) continue

            // The bright cores of the spot: connected samples near its peak brightness.
            val coreMin = peak * 3 / 5
            var subs = 0
            for (k in 0 until count) {
                val s = queue[k]
                if (mask[s] != 2.toByte() || (value[s].toInt() and 0xFF) < coreMin) continue
                var subCount = 0
                var subHead = 0
                subQueue[subCount++] = s
                mask[s] = 3
                var sumW = 0.0
                var sumX = 0.0
                var sumY = 0.0
                var corePeak = 0
                var sumU = 0L
                var sumV = 0L
                while (subHead < subCount) {
                    val p = subQueue[subHead++]
                    val px = p % cw
                    val py = p / cw
                    val value = value[p].toInt() and 0xFF
                    val weight = (value - coreMin + 1).toDouble()
                    sumW += weight
                    sumX += weight * px
                    sumY += weight * py
                    if (value > corePeak) corePeak = value
                    sumU += (u[p].toInt() and 0xFF) - 128
                    sumV += (v[p].toInt() and 0xFF) - 128
                    for (ny in py - 1..py + 1) {
                        if (ny < 0 || ny >= ch) continue
                        for (nx in px - 1..px + 1) {
                            if (nx < 0 || nx >= cw) continue
                            val q = ny * cw + nx
                            if (mask[q] == 2.toByte() && (this.value[q].toInt() and 0xFF) >= coreMin) {
                                mask[q] = 3
                                subQueue[subCount++] = q
                            }
                        }
                    }
                }
                if (subCount < minArea || subs == MAX_SUB) continue
                subX[subs] = sumX / sumW
                subY[subs] = sumY / sumW
                subArea[subs] = subCount
                subPeak[subs] = corePeak
                subU[subs] = sumU
                subV[subs] = sumV
                subs++
            }
            if (subs == 0) continue

            for (s in 0 until subs) {
                val meanU = subU[s].toFloat() / subArea[s]
                val meanV = subV[s].toFloat() / subArea[s]
                val cls = colours.classify(meanU, meanV, chromaThreshold.toFloat(), subPeak[s] >= LEARN_PEAK && subArea[s] >= LEARN_AREA)
                out.add(
                    Blob(
                        // chroma sample (x, y) covers pixels 2x..2x+1, so its centre is at 2x + 1
                        u = subX[s].toFloat() * 2f + 1f,
                        v = subY[s].toFloat() * 2f + 1f,
                        area = subArea[s],
                        peak = subPeak[s],
                        meanU = meanU,
                        meanV = meanV,
                        cls = cls,
                    )
                )
            }
        }
        colours.endFrame()
    }

    companion object {
        /** Side of a background block in chroma samples. */
        private const val BLOCK_SHIFT = 5
        private const val BLOCK = 1 shl BLOCK_SHIFT
        private const val BIN_SHIFT = 3
        private const val BINS = 256 shr BIN_SHIFT
        private const val MAX_SUB = 12

        /** Only spots this bright and large teach the colour model: those are LEDs, not glints. */
        private const val LEARN_PEAK = 250
        private const val LEARN_AREA = 4

        /** Strongest of the red, green and blue channels of a YUV sample (BT.601), 0..255. */
        fun value(luma: Int, du: Int, dv: Int): Int {
            val red = luma + ((359 * dv) shr 8)
            val blue = luma + ((454 * du) shr 8)
            val green = luma - ((88 * du + 183 * dv) shr 8)
            val max = maxOf(red, maxOf(green, blue))
            return if (max > 255) 255 else max
        }
    }
}
