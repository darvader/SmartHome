package com.darvader.smarthome.ledstrip.christmas.scan.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Decides whether a chroma vector is the beacon's red, blue or green.
 *
 * What the camera makes of the three LED colours depends on the exposure, the white balance and
 * the light in the room (the tree itself tints everything), so the reference direction of each
 * colour follows the blobs actually seen: it is the decaying average direction of the blobs that
 * were close to it. A reference never moves further than [MAX_DRIFT_DEG] from where it started.
 */
class ColourModel {
    /** A blob gets a colour when its direction is within this angle of the reference (cosine). */
    var acceptCos = cos(Math.toRadians(28.0)).toFloat()
    private val learnCos = cos(Math.toRadians(35.0)).toFloat()
    private val driftCos = cos(Math.toRadians(MAX_DRIFT_DEG)).toFloat()

    private val startU = FloatArray(3)
    private val startV = FloatArray(3)
    private val centreU = FloatArray(3)
    private val centreV = FloatArray(3)
    private val sumU = DoubleArray(3)
    private val sumV = DoubleArray(3)
    private val weight = DoubleArray(3)

    init {
        for (c in 0 until 3) {
            startU[c] = cos(Math.toRadians(START_DEG[c])).toFloat()
            startV[c] = sin(Math.toRadians(START_DEG[c])).toFloat()
            centreU[c] = startU[c]
            centreV[c] = startV[c]
        }
    }

    /** Direction of the reference of class [cls] in degrees, for diagnosis. */
    fun centreDeg(cls: Int): Double =
        (Math.toDegrees(Math.atan2(centreV[cls].toDouble(), centreU[cls].toDouble())) + 360.0) % 360.0

    /**
     * Colour class of the chroma vector ([du], [dv]). With [learn] the vector also moves the
     * reference; only blobs that certainly are LEDs should do that.
     */
    fun classify(du: Float, dv: Float, minLength: Float, learn: Boolean): Int {
        val length = sqrt(du * du + dv * dv)
        if (length < minLength || length == 0f) return Cls.AMBIGUOUS
        val x = du / length
        val y = dv / length
        var best = 0
        var bestCos = -2f
        for (c in 0 until 3) {
            val d = x * centreU[c] + y * centreV[c]
            if (d > bestCos) {
                bestCos = d
                best = c
            }
        }
        if (learn && bestCos >= learnCos) {
            sumU[best] += x
            sumV[best] += y
            weight[best] += 1.0
        }
        return if (bestCos >= acceptCos) best else Cls.AMBIGUOUS
    }

    /** Call once per frame, after all its blobs were classified. */
    fun endFrame() {
        for (c in 0 until 3) {
            if (weight[c] >= MIN_WEIGHT) {
                val n = sqrt(sumU[c] * sumU[c] + sumV[c] * sumV[c])
                if (n > 0.0) {
                    val x = (sumU[c] / n).toFloat()
                    val y = (sumV[c] / n).toFloat()
                    if (x * startU[c] + y * startV[c] >= driftCos) {
                        centreU[c] = x
                        centreV[c] = y
                    }
                }
            }
            sumU[c] *= DECAY
            sumV[c] *= DECAY
            weight[c] *= DECAY
        }
    }

    companion object {
        /** Starting directions of red, blue and green in the (U - 128, V - 128) plane. */
        private val START_DEG = doubleArrayOf(95.0, 351.0, 240.0)
        private const val MAX_DRIFT_DEG = 40.0
        private const val MIN_WEIGHT = 20.0
        private const val DECAY = 0.97
    }
}
