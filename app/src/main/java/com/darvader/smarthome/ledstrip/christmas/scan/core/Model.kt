package com.darvader.smarthome.ledstrip.christmas.scan.core

import kotlin.math.sqrt

/** Colour class of a blob. */
object Cls {
    const val RED = 0
    const val BLUE = 1
    const val GREEN = 2
    const val AMBIGUOUS = 3
}

/**
 * One bright coloured spot in a camera image. [u], [v] are pixels of the CPU image in its native
 * (sensor) orientation, x to the right and y down.
 */
class Blob(
    val u: Float,
    val v: Float,
    /** Size in chroma samples (2 x 2 pixels each). */
    val area: Int,
    /** Brightness of the strongest colour channel at the brightest point, 0..255. */
    val peak: Int,
    val meanU: Float,
    val meanV: Float,
    val cls: Int,
)

class Intrinsics(val fx: Double, val fy: Double, val cx: Double, val cy: Double, val width: Int, val height: Int)

/**
 * Rigid transform from camera to scan coordinates. The camera looks along -Z with +X to the right
 * and +Y up in the image, like ARCore's Camera.getPose().
 */
class Pose(
    val tx: Double, val ty: Double, val tz: Double,
    val qx: Double, val qy: Double, val qz: Double, val qw: Double,
) {
    fun position(): DoubleArray = doubleArrayOf(tx, ty, tz)

    /** Rotates [v] from camera to scan coordinates. */
    fun rotate(v: DoubleArray): DoubleArray = rotate(v, qx, qy, qz, qw)

    /** Rotates [v] from scan to camera coordinates. */
    fun rotateInverse(v: DoubleArray): DoubleArray = rotate(v, -qx, -qy, -qz, qw)

    /** Scan coordinates of a point given in camera coordinates. */
    fun transform(p: DoubleArray): DoubleArray {
        val r = rotate(p)
        return doubleArrayOf(r[0] + tx, r[1] + ty, r[2] + tz)
    }

    /** Camera coordinates of a point given in scan coordinates. */
    fun inverseTransform(p: DoubleArray): DoubleArray =
        rotateInverse(doubleArrayOf(p[0] - tx, p[1] - ty, p[2] - tz))

    companion object {
        /** The pose a fraction [a] of the way from [p] to [q]; [a] may go a little beyond 0..1. */
        fun interpolate(p: Pose, q: Pose, a: Double): Pose {
            val sign = if (p.qx * q.qx + p.qy * q.qy + p.qz * q.qz + p.qw * q.qw < 0.0) -1.0 else 1.0
            val x = p.qx + a * (sign * q.qx - p.qx)
            val y = p.qy + a * (sign * q.qy - p.qy)
            val z = p.qz + a * (sign * q.qz - p.qz)
            val w = p.qw + a * (sign * q.qw - p.qw)
            val n = sqrt(x * x + y * y + z * z + w * w)
            return Pose(
                p.tx + a * (q.tx - p.tx), p.ty + a * (q.ty - p.ty), p.tz + a * (q.tz - p.tz),
                x / n, y / n, z / n, w / n,
            )
        }
    }

    private fun rotate(v: DoubleArray, x: Double, y: Double, z: Double, w: Double): DoubleArray {
        // v + 2 q x (q x v + w v)
        val cx = y * v[2] - z * v[1] + w * v[0]
        val cy = z * v[0] - x * v[2] + w * v[1]
        val cz = x * v[1] - y * v[0] + w * v[2]
        return doubleArrayOf(
            v[0] + 2.0 * (y * cz - z * cy),
            v[1] + 2.0 * (z * cx - x * cz),
            v[2] + 2.0 * (x * cy - y * cx),
        )
    }
}

/** Everything the scan needs from one camera frame. */
class FrameObs(
    val index: Int,
    /** Start of the exposure of the first image row, camera clock. */
    val tNs: Long,
    val exposureNs: Long,
    /** Time between the first and the last image row (rolling shutter). */
    val skewNs: Long,
    val tracking: Boolean,
    val pose: Pose,
    val intrinsics: Intrinsics,
    val blobs: List<Blob>,
) {
    /** Middle of the exposure of image row [v]. */
    fun timeOfRow(v: Float): Long =
        tNs + exposureNs / 2 + (skewNs * (v / intrinsics.height)).toLong()
}

object Vec {
    fun sub(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    fun add(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[0] + b[0], a[1] + b[1], a[2] + b[2])
    fun scale(a: DoubleArray, s: Double) = doubleArrayOf(a[0] * s, a[1] * s, a[2] * s)
    fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    fun norm(a: DoubleArray) = sqrt(dot(a, a))
    fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )

    fun normalize(a: DoubleArray): DoubleArray {
        val n = norm(a)
        return if (n > 0.0) scale(a, 1.0 / n) else doubleArrayOf(0.0, 0.0, 0.0)
    }

    fun distance(a: DoubleArray, b: DoubleArray) = norm(sub(a, b))
}

/** Pinhole model of the CPU image. The one place that knows the pixel and axis conventions. */
object CameraModel {
    /** Unit direction, in camera coordinates, of the ray through pixel ([u], [v]). */
    fun pixelToRay(k: Intrinsics, u: Double, v: Double): DoubleArray =
        Vec.normalize(doubleArrayOf((u - k.cx) / k.fx, -(v - k.cy) / k.fy, -1.0))

    /** Pixel of a point given in camera coordinates, or null when it is behind the camera. */
    fun rayToPixel(k: Intrinsics, p: DoubleArray): DoubleArray? {
        if (p[2] > -1e-6) return null
        val depth = -p[2]
        return doubleArrayOf(k.cx + k.fx * p[0] / depth, k.cy - k.fy * p[1] / depth)
    }

    /** Ray of a pixel in scan coordinates: origin (the camera) and unit direction. */
    fun worldRay(pose: Pose, k: Intrinsics, u: Double, v: Double): Pair<DoubleArray, DoubleArray> =
        Pair(pose.position(), pose.rotate(pixelToRay(k, u, v)))

    /** Pixel at which a point in scan coordinates appears, or null when behind the camera. */
    fun project(pose: Pose, k: Intrinsics, point: DoubleArray): DoubleArray? =
        rayToPixel(k, pose.inverseTransform(point))
}
