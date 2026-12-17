package com.darvader.smarthome.ledstrip.christmas.scan

import android.media.Image
import com.darvader.smarthome.ledstrip.christmas.scan.core.Intrinsics
import com.darvader.smarthome.ledstrip.christmas.scan.core.Pose
import java.nio.ByteBuffer

/**
 * A camera frame copied out of ARCore: packed Y, U and V planes plus the pose and timing that
 * belong to it. Instances are reused through [YuvFramePool] to avoid allocating megabytes per frame.
 */
class YuvFrame {
    var width = 0
    var height = 0
    var y = ByteArray(0)
    var u = ByteArray(0)
    var v = ByteArray(0)
    private var scratch = ByteArray(0)

    var index = 0
    var tNs = 0L
    var exposureNs = 0L
    var skewNs = 0L
    var tracking = false
    lateinit var pose: Pose
    lateinit var intrinsics: Intrinsics

    /** Maps CPU image pixels to view pixels: x' = a[0] u + a[1] v + a[2], y' = a[3] u + a[4] v + a[5]. */
    val imageToView = FloatArray(6)

    /** Copies a YUV_420_888 image, removing row padding and chroma interleaving. */
    fun copyFrom(image: Image) {
        width = image.width
        height = image.height
        val chromaSize = (width / 2) * (height / 2)
        if (y.size != width * height) y = ByteArray(width * height)
        if (u.size != chromaSize) {
            u = ByteArray(chromaSize)
            v = ByteArray(chromaSize)
        }
        val planes = image.planes
        copyPlane(planes[0].buffer, planes[0].rowStride, planes[0].pixelStride, width, height, y)
        copyPlane(planes[1].buffer, planes[1].rowStride, planes[1].pixelStride, width / 2, height / 2, u)
        copyPlane(planes[2].buffer, planes[2].rowStride, planes[2].pixelStride, width / 2, height / 2, v)
    }

    private fun copyPlane(buffer: ByteBuffer, rowStride: Int, pixelStride: Int, w: Int, h: Int, out: ByteArray) {
        buffer.rewind()
        if (pixelStride == 1 && rowStride == w) {
            buffer.get(out, 0, minOf(out.size, buffer.remaining()))
            return
        }
        // Bulk copy first: reading a ByteBuffer byte by byte is far slower than reading an array.
        val available = buffer.remaining()
        if (scratch.size < available) scratch = ByteArray(available)
        buffer.get(scratch, 0, available)
        var target = 0
        for (row in 0 until h) {
            var source = row * rowStride
            for (col in 0 until w) {
                out[target++] = if (source < available) scratch[source] else 0
                source += pixelStride
            }
        }
    }
}

/** A few reusable frames shared between the GL thread (fills them) and the vision thread. */
class YuvFramePool(size: Int) {
    private val free = java.util.concurrent.ArrayBlockingQueue<YuvFrame>(size)

    init {
        repeat(size) { free.add(YuvFrame()) }
    }

    /** A free frame, or null when the vision thread is behind and all frames are in use. */
    fun obtain(): YuvFrame? = free.poll()

    fun recycle(frame: YuvFrame) {
        free.offer(frame)
    }
}
