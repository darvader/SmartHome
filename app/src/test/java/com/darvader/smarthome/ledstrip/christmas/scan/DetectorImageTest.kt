package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.Blob
import com.darvader.smarthome.ledstrip.christmas.scan.core.BlobDetector
import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/**
 * Runs the detector on raw 1920x1080 yuv420p frames taken from a recorded video and writes
 * annotated crops. Only runs with DETECT_YUV=<file> DETECT_OUT=<directory> in the environment;
 * DETECT_CROP=x,y,w,h and DETECT_FRAMES=a,b,c select what is drawn.
 */
class DetectorImageTest {
    @Test
    fun annotateFrames() {
        val path = System.getenv("DETECT_YUV")
        assumeTrue(path != null)
        val outDir = File(System.getenv("DETECT_OUT") ?: ".")
        val width = 1920
        val height = 1080
        val frameBytes = width * height * 3 / 2
        val file = RandomAccessFile(path!!, "r")
        val frames = (file.length() / frameBytes).toInt()
        val crop = (System.getenv("DETECT_CROP") ?: "900,400,360,360").split(',').map { it.toInt() }
        val draw = (System.getenv("DETECT_FRAMES") ?: "10").split(',').map { it.toInt() }.toSet()
        val y = ByteArray(width * height)
        val u = ByteArray(width * height / 4)
        val v = ByteArray(width * height / 4)
        val detector = BlobDetector()
        val blobs = ArrayList<Blob>()
        val dump = StringBuilder()
        val report = StringBuilder("frame red blue green mixed ms\n")
        for (f in 0 until frames) {
            file.seek(f.toLong() * frameBytes)
            file.readFully(y)
            file.readFully(u)
            file.readFully(v)
            val started = System.nanoTime()
            detector.detect(y, u, v, width, height, blobs)
            val ms = (System.nanoTime() - started) / 1e6
            val counts = IntArray(4)
            for (b in blobs) {
                counts[b.cls]++
                dump.append("$f,${b.u},${b.v},${b.area},${b.peak},${b.meanU},${b.meanV},${b.cls}\n")
            }
            report.append("$f ${counts[0]} ${counts[1]} ${counts[2]} ${counts[3]} ${"%.1f".format(java.util.Locale.US, ms)} centres ${detector.colours.centreDeg(0).toInt()} ${detector.colours.centreDeg(1).toInt()} ${detector.colours.centreDeg(2).toInt()}\n")
            if (f !in draw) continue
            val scale = 3
            val w = crop[2] * scale
            val h = crop[3] * scale
            val rgb = ByteArray(w * h * 3)
            for (py in 0 until h) for (px in 0 until w) {
                val sx = crop[0] + px / scale
                val sy = crop[1] + py / scale
                val luma = y[sy * width + sx].toInt() and 0xFF
                val du = (u[(sy / 2) * (width / 2) + sx / 2].toInt() and 0xFF) - 128
                val dv = (v[(sy / 2) * (width / 2) + sx / 2].toInt() and 0xFF) - 128
                val o = (py * w + px) * 3
                rgb[o] = (luma + 1.402 * dv).toInt().coerceIn(0, 255).toByte()
                rgb[o + 1] = (luma - 0.344 * du - 0.714 * dv).toInt().coerceIn(0, 255).toByte()
                rgb[o + 2] = (luma + 1.772 * du).toInt().coerceIn(0, 255).toByte()
            }
            for (b in blobs) {
                val x = ((b.u - crop[0]) * scale).toInt()
                val yy = ((b.v - crop[1]) * scale).toInt()
                val colour = when (b.cls) {
                    Cls.RED -> intArrayOf(255, 255, 0)
                    Cls.BLUE -> intArrayOf(0, 255, 255)
                    Cls.GREEN -> intArrayOf(0, 255, 0)
                    else -> intArrayOf(255, 255, 255)
                }
                // square outline, 15 px half side
                for (k in -15..15) for ((qx, qy) in listOf(x + k to yy - 15, x + k to yy + 15, x - 15 to yy + k, x + 15 to yy + k)) {
                    if (qx < 0 || qy < 0 || qx >= w || qy >= h) continue
                    val o = (qy * w + qx) * 3
                    rgb[o] = colour[0].toByte()
                    rgb[o + 1] = colour[1].toByte()
                    rgb[o + 2] = colour[2].toByte()
                }
            }
            File(outDir, "detect_$f.ppm").outputStream().use {
                it.write("P6\n$w $h\n255\n".toByteArray())
                it.write(rgb)
            }
        }
        File(outDir, "detect_blobs.csv").writeText(dump.toString())
        File(outDir, "detect_report.txt").writeText(report.toString())
    }
}
