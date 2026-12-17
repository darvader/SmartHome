package com.darvader.smarthome.ledstrip.christmas.scan.core

import java.io.BufferedReader
import java.io.Writer
import java.util.Locale

/**
 * Text record of a scan session: one header line, then one line per camera frame with its pose,
 * intrinsics and blobs. Recorded on the phone and replayed in unit tests.
 *
 *   H key=value ...
 *   F index tNs exposureNs skewNs tracking tx ty tz qx qy qz qw fx fy cx cy width height;blob;blob...
 *   blob = u,v,area,peak,meanU,meanV,cls
 */
object SessionLog {
    class Header(val values: Map<String, String>) {
        fun int(key: String, default: Int): Int = values[key]?.toIntOrNull() ?: default
    }

    fun writeHeader(out: Writer, values: Map<String, Any>) {
        out.write("H")
        for ((key, value) in values) out.write(" $key=$value")
        out.write("\n")
    }

    fun writeFrame(out: Writer, f: FrameObs) {
        val p = f.pose
        val k = f.intrinsics
        val sb = StringBuilder(64 + f.blobs.size * 32)
        sb.append("F ").append(f.index).append(' ').append(f.tNs).append(' ').append(f.exposureNs).append(' ')
            .append(f.skewNs).append(' ').append(if (f.tracking) 1 else 0)
        for (value in doubleArrayOf(p.tx, p.ty, p.tz)) sb.append(' ').append(String.format(Locale.US, "%.5f", value))
        for (value in doubleArrayOf(p.qx, p.qy, p.qz, p.qw)) sb.append(' ').append(String.format(Locale.US, "%.7f", value))
        for (value in doubleArrayOf(k.fx, k.fy, k.cx, k.cy)) sb.append(' ').append(String.format(Locale.US, "%.3f", value))
        sb.append(' ').append(k.width).append(' ').append(k.height)
        // No String.format here: with hundreds of blobs per frame it costs more than the detection.
        for (b in f.blobs) {
            sb.append(';')
            appendTenths(sb, b.u)
            sb.append(',')
            appendTenths(sb, b.v)
            sb.append(',').append(b.area).append(',').append(b.peak).append(',')
                .append(Math.round(b.meanU)).append(',').append(Math.round(b.meanV)).append(',').append(b.cls)
        }
        sb.append('\n')
        out.write(sb.toString())
    }

    /** Appends [value] with one decimal. */
    private fun appendTenths(sb: StringBuilder, value: Float) {
        var tenths = Math.round(value * 10f)
        if (tenths < 0) {
            sb.append('-')
            tenths = -tenths
        }
        sb.append(tenths / 10).append('.').append(tenths % 10)
    }

    /** Reads a whole session. [onFrame] is called for every frame in order. */
    fun read(reader: BufferedReader, onFrame: (FrameObs) -> Unit): Header {
        var header = Header(emptyMap())
        while (true) {
            val line = reader.readLine() ?: break
            if (line.startsWith("H")) {
                header = Header(
                    line.split(' ').drop(1).filter { it.contains('=') }
                        .associate { it.substringBefore('=') to it.substringAfter('=') }
                )
            } else if (line.startsWith("F ")) {
                onFrame(parseFrame(line))
            }
        }
        return header
    }

    private fun parseFrame(line: String): FrameObs {
        val parts = line.split(';')
        val h = parts[0].split(' ')
        val blobs = ArrayList<Blob>(parts.size - 1)
        for (i in 1 until parts.size) {
            val b = parts[i].split(',')
            blobs.add(
                Blob(b[0].toFloat(), b[1].toFloat(), b[2].toInt(), b[3].toInt(), b[4].toFloat(), b[5].toFloat(), b[6].toInt())
            )
        }
        return FrameObs(
            index = h[1].toInt(),
            tNs = h[2].toLong(),
            exposureNs = h[3].toLong(),
            skewNs = h[4].toLong(),
            tracking = h[5] == "1",
            pose = Pose(
                h[6].toDouble(), h[7].toDouble(), h[8].toDouble(),
                h[9].toDouble(), h[10].toDouble(), h[11].toDouble(), h[12].toDouble(),
            ),
            intrinsics = Intrinsics(
                h[13].toDouble(), h[14].toDouble(), h[15].toDouble(), h[16].toDouble(), h[17].toInt(), h[18].toInt(),
            ),
            blobs = blobs,
        )
    }
}
