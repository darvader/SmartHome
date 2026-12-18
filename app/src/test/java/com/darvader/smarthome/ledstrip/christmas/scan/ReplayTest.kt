package com.darvader.smarthome.ledstrip.christmas.scan

import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls
import com.darvader.smarthome.ledstrip.christmas.scan.core.FrameObs
import com.darvader.smarthome.ledstrip.christmas.scan.core.RayBundle
import com.darvader.smarthome.ledstrip.christmas.scan.core.ScanPipeline
import com.darvader.smarthome.ledstrip.christmas.scan.core.SessionLog
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Runs a session recorded on the phone through the pipeline and writes a report. Only runs when
 * the environment names a recording: SCAN_LOG=<file.log.gz> SCAN_REPORT=<output directory>.
 */
class ReplayTest {
    @Test
    fun replayRecordedSession() {
        val path = System.getenv("SCAN_LOG")
        assumeTrue(path != null)
        val outDir = File(System.getenv("SCAN_REPORT") ?: ".")
        val frames = ArrayList<FrameObs>()
        val header = GZIPInputStream(File(path!!).inputStream()).bufferedReader().use { reader ->
            SessionLog.read(reader) { frames.add(it) }
        }
        val pipeline = ScanPipeline(header.int("leds", 550), header.int("slotMs", 133))
        pipeline.keepTracks = true
        System.getenv("SCAN_GATE")?.let { pipeline.tracker.gatePx = it.toDouble() }
        System.getenv("SCAN_MISSED")?.let { pipeline.tracker.maxMissed = it.toInt() }
        System.getenv("SCAN_POSE_MS")?.let { pipeline.poseTimeNs = (it.toDouble() * 1e6).toLong() }
        System.getenv("SCAN_NO_RS")?.let { pipeline.rollingShutter = false }
        System.getenv("SCAN_INLIER")?.let { pipeline.triangulator.inlierDeg = it.toDouble() }
        System.getenv("SCAN_RMS")?.let { pipeline.triangulator.maxRmsDeg = it.toDouble() }
        val out = StringBuilder()
        fun say(text: String) { out.append(text).append('\n') }
        val started = System.nanoTime()
        var labelled = 0
        for ((i, f) in frames.withIndex()) {
            val leds = pipeline.onFrame(f)
            labelled += leds.count { it >= 0 }
            if (i % 150 == 149) {
                val s = pipeline.solve()
                say("frame ${i + 1}: live identified ${pipeline.liveIdentified}, solved ${s.solved}, located ${s.locatedCount}, depth ${"%.2f".format(Locale.US, pipeline.tracker.sceneDepth)}")
            }
        }
        val perFrameMs = (System.nanoTime() - started) / 1e6 / frames.size
        pipeline.tracker.endAll()
        say("frames ${frames.size}, ${"%.2f".format(Locale.US, perFrameMs)} ms per frame including solves, labelled blobs $labelled")
        say("clock locked ${pipeline.clock.locked} cycles ${pipeline.clock.cyclesUsed} rate ${"%.6f".format(Locale.US, pipeline.clock.rate)}")

        val decoded = pipeline.decodeAll()
        val lengths = decoded.map { it.first.size }.sorted()
        fun q(list: List<Int>, f: Double) = if (list.isEmpty()) 0 else list[((list.size - 1) * f).toInt()]
        say("tracks kept ${decoded.size}; samples per track median ${q(lengths, .5)} p75 ${q(lengths, .75)} p90 ${q(lengths, .9)} max ${q(lengths, 1.0)}")
        say("tracks with >=30 ${lengths.count { it >= 30 }}, >=56 (14 slots) ${lengths.count { it >= 56 }}, >=128 ${lengths.count { it >= 128 }}")
        val segments = decoded.flatMap { it.second }
        say("identified stretches ${segments.size} on ${decoded.count { it.second.isNotEmpty() }} tracks; distinct LEDs ${segments.map { it.led }.toSet().size}")
        val longUnidentified = decoded.count { it.second.isEmpty() && it.first.size >= 70 }
        say("tracks >= 70 samples without identification $longUnidentified")
        val matched = segments.map { it.matched }.sorted()
        say("matched slots per stretch median ${q(matched, .5)} p90 ${q(matched, .9)} max ${q(matched, 1.0)}; with bad slots ${segments.count { it.bad.isNotEmpty() }}")

        // How identified LEDs were seen: samples per expected-red and expected-blue slot, and what
        // the samples in those slots were classified as.
        val confusion = Array(3) { IntArray(4) }
        val slotSamples = IntArray(3)
        val slotCount = IntArray(3)
        val endsBefore = IntArray(3)
        for ((t, segs) in decoded) for (s in segs) {
            val word = pipeline.code.words[s.led]
            val perSlot = HashMap<Long, Int>()
            var lastSlot = 0L
            for (i in s.from until s.to) {
                val f = frames[t.frame[i]]
                val mid = f.timeOfRow(t.v[i])
                val n = Math.floor(pipeline.clock.slot(mid)).toLong()
                lastSlot = n
                perSlot.merge(n, 1, Int::plus)
                val pos = Math.floorMod(n, 16L).toInt()
                val expected = if (pos == 0) 2 else if ((word shr (pos - 1)) and 1 == 1) 0 else 1
                val half = f.exposureNs / 2 + 12_000_000L
                if (pipeline.clock.cleanSlot(mid - half, mid + half) == n) confusion[expected][t.cls[i].toInt()]++
            }
            val first = perSlot.keys.min()
            for (n in first..lastSlot) {
                val pos = Math.floorMod(n, 16L).toInt()
                val expected = if (pos == 0) 2 else if ((word shr (pos - 1)) and 1 == 1) 0 else 1
                slotCount[expected]++
                slotSamples[expected] += perSlot[n] ?: 0
            }
            if (s.to == t.size && t.frame[t.size - 1] < frames.size - 10) {
                val pos = Math.floorMod(lastSlot + 1, 16L).toInt()
                endsBefore[if (pos == 0) 2 else if ((word shr (pos - 1)) and 1 == 1) 0 else 1]++
            }
        }
        for ((e, name) in listOf("red", "blue", "green").withIndex()) {
            say("expected $name: slots ${slotCount[e]}, samples per slot ${"%.2f".format(Locale.US, slotSamples[e] / maxOf(1, slotCount[e]).toDouble())}, " +
                "seen as R/B/G/mixed ${confusion[e].joinToString("/")}, tracks ending right before such a slot ${endsBefore[e]}")
        }

        val solution = pipeline.solve()
        say("solution: identified ${solution.identified}, solved ${solution.solved}, located ${solution.locatedCount}, rays ${solution.rays}")
        val solved = solution.leds.filterNotNull()
        if (solved.isNotEmpty()) {
            val rms = solved.map { it.rmsDeg }.sorted()
            val base = solved.map { it.baselineDeg }.sorted()
            val share = solved.map { it.rays.toDouble() / it.total }.sorted()
            say("rms deg median %.3f p90 %.3f; baseline deg median %.1f p10 %.1f; agreeing share median %.2f p10 %.2f".format(
                Locale.US, rms[rms.size / 2], rms[(rms.size * .9).toInt()], base[base.size / 2], base[(base.size * .1).toInt()],
                share[share.size / 2], share[(share.size * .1).toInt()]))
        }
        // Why identified LEDs were not solved.
        val reasons = HashMap<String, Int>()
        for (b in pipeline.collectRays()) {
            if (b != null && pipeline.triangulator.solve(b) == null) reasons.merge(pipeline.triangulator.lastReject, 1, Int::plus)
        }
        say("not solved because: $reasons")

        // The finished tree, and two views of it as pictures.
        val model = com.darvader.smarthome.ledstrip.christmas.scan.core.TreeFrame.build(solution.leds, frames.first { it.tracking }.pose.position())
        if (model == null) {
            say("tree: not enough LEDs")
        } else {
            say("tree: measured ${model.measuredCount} of ${model.count}, rejected ${model.rejected}, height %.3f m, weak solutions ${solution.leds.count { it?.weak == true }}".format(Locale.US, model.heightM))
            val size = 600
            val scale = size / (model.heightM * 1.15f)
            for ((name, ax, ay, flip) in listOf(Triple("front", 0, 1).let { listOf(it.first, it.second, it.third, 1) }, listOf("top", 0, 2, 0), listOf("side", 2, 1, 1))) {
                val rgb = ByteArray(size * size * 3)
                for (i in 0 until model.count) {
                    val px = (size / 2 + model.xyz[i * 3 + (ax as Int)] * scale).toInt()
                    val raw = model.xyz[i * 3 + (ay as Int)] * scale
                    val py = if (flip == 1) (size - 20 - raw).toInt() else (size / 2 + raw).toInt()
                    val hue = i.toFloat() / model.count
                    val colour = if (!model.measured[i]) intArrayOf(90, 90, 90) else intArrayOf((255 * (1 - hue)).toInt(), (255 * (1 - Math.abs(hue - 0.5f) * 2)).toInt(), (255 * hue).toInt())
                    for (dy in -2..2) for (dx in -2..2) {
                        val qx = px + dx
                        val qy = py + dy
                        if (qx < 0 || qy < 0 || qx >= size || qy >= size) continue
                        for (c in 0 until 3) rgb[(qy * size + qx) * 3 + c] = colour[c].toByte()
                    }
                }
                File(outDir, "tree_$name.ppm").outputStream().use {
                    it.write("P6\n$size $size\n255\n".toByteArray())
                    it.write(rgb)
                }
            }
            File(outDir, "tree.bin").writeBytes(model.toBlob())
        }

        val csv = StringBuilder("led,x,y,z,rays,total,tracks,baselineDeg,rmsDeg\n")
        for ((i, s) in solution.leds.withIndex()) {
            if (s == null) continue
            csv.append(String.format(Locale.US, "%d,%.4f,%.4f,%.4f,%d,%d,%d,%.1f,%.3f\n", i, s.x, s.y, s.z, s.rays, s.total, s.tracks, s.baselineDeg, s.rmsDeg))
        }
        File(outDir, "replay_points.csv").writeText(csv.toString())
        val seg = StringBuilder("track,led,from,to,matched,bad,firstFrame,lastFrame\n")
        for ((t, segs) in decoded) for (s in segs) {
            seg.append("${t.id},${s.led},${s.from},${s.to},${s.matched},${s.bad.size / 2},${t.frame[s.from]},${t.frame[s.to - 1]}\n")
        }
        File(outDir, "replay_segments.csv").writeText(seg.toString())
        File(outDir, "replay_scan_report.txt").writeText(pipeline.report())
        File(outDir, "replay_report.txt").writeText(out.toString())
        println(out)
    }
}
