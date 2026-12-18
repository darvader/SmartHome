package com.darvader.smarthome.ledstrip.christmas.scan

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.databinding.ActivityTreeScanBinding
import com.darvader.smarthome.ledstrip.christmas.ChristmasStrip
import com.darvader.smarthome.ledstrip.christmas.TreeShape
import com.darvader.smarthome.ledstrip.christmas.scan.core.Blob
import com.darvader.smarthome.ledstrip.christmas.scan.core.BlobDetector
import com.darvader.smarthome.ledstrip.christmas.scan.core.Cls
import com.darvader.smarthome.ledstrip.christmas.scan.core.FrameObs
import com.darvader.smarthome.ledstrip.christmas.scan.core.Intrinsics
import com.darvader.smarthome.ledstrip.christmas.scan.core.Pose
import com.darvader.smarthome.ledstrip.christmas.scan.core.ScanPipeline
import com.darvader.smarthome.ledstrip.christmas.scan.core.ScanSolution
import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeFrame
import com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.ImageMetadata
import com.google.ar.core.PlaybackStatus
import com.google.ar.core.RecordingConfig
import com.google.ar.core.Session
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.EnumSet
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import com.google.ar.core.Pose as ArPose

/**
 * Scans the Christmas tree: the tree shows the scan beacon (see BeaconCode) while the user walks
 * around it with the phone. ARCore supplies the camera pose of every frame.
 *
 * Threads: the GL thread drives ARCore and copies each camera image, the vision thread finds the
 * LEDs in it and follows them, the solver thread works out the positions every few seconds, the
 * UI thread shows the result.
 */
class TreeScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTreeScanBinding
    private lateinit var renderer: ScanRenderer
    private val ui = Handler(Looper.getMainLooper())

    @Volatile private var session: Session? = null
    private var installRequested = false
    private var cameraConfigText = ""

    private val pool = YuvFramePool(3)
    private val queue = ArrayBlockingQueue<YuvFrame>(2)
    private var visionThread: Thread? = null
    @Volatile private var visionRunning = false

    // Scan state. scanning and anchor are written on the UI and GL threads, read on all three.
    @Volatile private var scanning = false
    @Volatile private var anchorRequested = false
    @Volatile private var anchor: Anchor? = null
    /** Origin of the scan frame in ARCore world coordinates, used when there is no anchor. */
    @Volatile private var origin: FloatArray? = null
    @Volatile private var useAnchor = true
    @Volatile private var recorder: SessionRecorder? = null
    @Volatile private var frameIndex = 0
    private var videoFile: File? = null
    /** Recorded video that is being played back instead of the live camera, if any. */
    @Volatile private var replayFile: File? = null

    // The scan itself. The pipeline is created on the vision thread once the LED count is known.
    @Volatile private var pipeline: ScanPipeline? = null
    @Volatile private var solution: ScanSolution? = null
    /** Located LEDs as last sent to the tree, one bit each. */
    @Volatile private var foundMask: ByteArray? = null
    @Volatile private var scanStartedAt = 0L
    private var solverThread: Thread? = null
    /** The finished map of the last scan, ready to upload. */
    private var model: TreeModel? = null

    // Statistics for the status text.
    private var lastTimestamp = 0L
    @Volatile private var dropped = 0
    @Volatile private var stats = "Starting camera…"
    @Volatile private var trackingText = ""
    /** Where the detector currently sees red, blue and green; for the scan report. */
    @Volatile private var colourText = ""
    /** Why ARCore does not know where the phone is, or null while it does. */
    @Volatile private var trackingLost: TrackingFailureReason? = null
    /** True between Stop and the result. */
    private var working = false

    private val level: Int get() = binding.scanLevel.progress.coerceIn(1, 255)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTreeScanBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        renderer = ScanRenderer({ session }, { displayRotation() }, ::onFrame)
        binding.scanSurface.apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        binding.scanStart.setOnClickListener { if (scanning) stopScan() else startScan() }
        binding.scanStart.setOnLongClickListener {
            replayNewestVideo()
            true
        }
        binding.scanUpload.setOnClickListener { upload() }
        binding.scanAgain.setOnClickListener { binding.scanResult.visibility = View.GONE }
        binding.scanDetails.setOnClickListener {
            // Frame rate, exposure, blob counts and the video recording are for finding faults.
            val show = binding.scanStatus.visibility != View.VISIBLE
            binding.scanStatus.visibility = if (show) View.VISIBLE else View.GONE
            binding.scanRecordVideo.visibility = if (show) View.VISIBLE else View.GONE
        }
        binding.scanResultTree.turnable = true
        binding.scanResultTree.dotDp = 1.6f
        binding.scanLevel.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                showLevel()
                if (scanning) sendBeacon()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        showLevel()
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
            return
        }
        if (session == null) {
            try {
                if (ArCoreApk.getInstance().requestInstall(this, !installRequested) ==
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED
                ) {
                    installRequested = true
                    return
                }
                session = createSession()
            } catch (e: Exception) {
                Log.e(TAG, "ARCore not available", e)
                stats = "ARCore is not available: ${e.javaClass.simpleName} ${e.message ?: ""}"
                say(stats)
                return
            }
        }
        try {
            session?.resume()
        } catch (e: Exception) {
            Log.e(TAG, "Camera not available", e)
            stats = "Camera is not available: ${e.message ?: e.javaClass.simpleName}"
            say(stats)
            session = null
            return
        }
        renderer.invalidateGeometry()
        binding.scanSurface.onResume()
        startVision()
        ui.post(statusUpdater)
    }

    override fun onPause() {
        super.onPause()
        if (scanning) stopScan()
        ui.removeCallbacks(statusUpdater)
        binding.scanSurface.onPause()
        session?.pause()
        stopVision()
    }

    override fun onDestroy() {
        super.onDestroy()
        val old = session
        session = null
        // Closing an ARCore session can take seconds.
        if (old != null) Thread { old.close() }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_REQUEST && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int = windowManager.defaultDisplay.rotation

    /** Session with the largest CPU image up to 1920 x 1080 and everything but tracking off. */
    private fun createSession(): Session {
        val session = Session(this)
        val replay = replayFile
        if (replay != null) session.setPlaybackDatasetUri(Uri.fromFile(replay))
        val filter = CameraConfigFilter(session)
            .setTargetFps(EnumSet.of(CameraConfig.TargetFps.TARGET_FPS_30))
            .setFacingDirection(CameraConfig.FacingDirection.BACK)
        val configs = session.getSupportedCameraConfigs(filter)
        for (c in configs) {
            Log.i(TAG, "Camera config: cpu ${c.imageSize} texture ${c.textureSize} fps ${c.fpsRange}")
        }
        val best = configs
            .filter { it.imageSize.width <= 1920 && it.imageSize.height <= 1080 }
            .maxByOrNull { it.imageSize.width * it.imageSize.height }
        if (best != null) {
            try {
                session.cameraConfig = best
                cameraConfigText = "${best.imageSize.width}x${best.imageSize.height} ${best.fpsRange}fps"
            } catch (e: Exception) {
                // A replayed recording brings its own camera configuration.
                Log.w(TAG, "Camera config not applied: $e")
            }
        }
        val config = Config(session).apply {
            updateMode = Config.UpdateMode.BLOCKING
            focusMode = Config.FocusMode.FIXED
            planeFindingMode = Config.PlaneFindingMode.DISABLED
            lightEstimationMode = Config.LightEstimationMode.DISABLED
            depthMode = Config.DepthMode.DISABLED
            instantPlacementMode = Config.InstantPlacementMode.DISABLED
        }
        session.configure(config)
        return session
    }

    // ---------- GL thread ----------

    /** Copies everything needed from an ARCore frame and queues it for the vision thread. */
    private fun onFrame(frame: Frame) {
        if (replayFile != null && scanning && session?.playbackStatus == PlaybackStatus.FINISHED) {
            ui.post { if (scanning) stopScan() }
            return
        }
        val timestamp = frame.androidCameraTimestamp
        if (timestamp == 0L || timestamp == lastTimestamp) return
        lastTimestamp = timestamp

        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        trackingText = if (tracking) "TRACKING" else "${camera.trackingState} ${camera.trackingFailureReason}"
        trackingLost = if (tracking) null else camera.trackingFailureReason

        if (anchorRequested && tracking) {
            // The scan frame: origin 1.5 m in front of the phone, axes parallel to ARCore's world
            // (y up). With an anchor the poses stay valid when ARCore adjusts its world. Anchors
            // cannot be created while a video is recorded (ARCore throws), and a replay must match
            // its recording, so both use the fixed origin instead.
            val ahead = camera.pose.transformPoint(floatArrayOf(0f, 0f, -1.5f))
            origin = ahead
            if (useAnchor) {
                try {
                    anchor = session?.createAnchor(ArPose.makeTranslation(ahead[0], ahead[1], ahead[2]))
                } catch (e: Exception) {
                    Log.e(TAG, "Could not create the scan anchor, using a fixed origin", e)
                }
            }
            anchorRequested = false
        }

        val out = pool.obtain()
        if (out == null) {
            dropped++
            return
        }
        try {
            frame.acquireCameraImage().use { out.copyFrom(it) }
        } catch (e: Exception) {
            pool.recycle(out)
            return
        }

        out.tNs = timestamp
        out.tracking = tracking
        out.exposureNs = 0L
        out.skewNs = 0L
        try {
            val metadata = frame.imageMetadata
            out.exposureNs = metadata.getLong(ImageMetadata.SENSOR_EXPOSURE_TIME)
            out.skewNs = metadata.getLong(ImageMetadata.SENSOR_ROLLING_SHUTTER_SKEW)
        } catch (e: Exception) {
            // Not every device reports these; the values stay 0.
        }

        val reference = anchor
        val fixed = origin
        val pose = when {
            reference != null -> reference.pose.inverse().compose(camera.pose)
            fixed != null -> ArPose.makeTranslation(-fixed[0], -fixed[1], -fixed[2]).compose(camera.pose)
            else -> camera.pose
        }
        out.pose = Pose(
            pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble(),
            pose.qx().toDouble(), pose.qy().toDouble(), pose.qz().toDouble(), pose.qw().toDouble(),
        )
        val k = camera.imageIntrinsics
        out.intrinsics = Intrinsics(
            k.focalLength[0].toDouble(), k.focalLength[1].toDouble(),
            k.principalPoint[0].toDouble(), k.principalPoint[1].toDouble(),
            k.imageDimensions[0], k.imageDimensions[1],
        )

        // Affine map from image pixels to view pixels, from three reference points.
        val view = FloatArray(6)
        frame.transformCoordinates2d(
            Coordinates2d.IMAGE_PIXELS, floatArrayOf(0f, 0f, 100f, 0f, 0f, 100f),
            Coordinates2d.VIEW, view,
        )
        out.imageToView[0] = (view[2] - view[0]) / 100f
        out.imageToView[1] = (view[4] - view[0]) / 100f
        out.imageToView[2] = view[0]
        out.imageToView[3] = (view[3] - view[1]) / 100f
        out.imageToView[4] = (view[5] - view[1]) / 100f
        out.imageToView[5] = view[1]

        if (!queue.offer(out)) {
            dropped++
            pool.recycle(out)
        }
    }

    // ---------- vision thread ----------

    private fun startVision() {
        if (visionThread != null) return
        visionRunning = true
        visionThread = Thread({ visionLoop() }, "tree-scan-vision").also { it.start() }
    }

    private fun stopVision() {
        visionRunning = false
        visionThread?.join(1000)
        visionThread = null
        while (true) pool.recycle(queue.poll() ?: break)
    }

    private fun visionLoop() {
        val detector = BlobDetector()
        val blobs = ArrayList<Blob>()
        var frames = 0
        var windowStart = System.nanoTime()
        var processNs = 0L
        var detectNs = 0L
        var fps = 0.0
        var processMs = 0.0
        var detectMs = 0.0

        while (visionRunning) {
            val frame = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
            val started = System.nanoTime()
            detector.detect(frame.y, frame.u, frame.v, frame.width, frame.height, blobs)
            detectNs += System.nanoTime() - started
            colourText = "${detector.colours.centreDeg(Cls.RED).toInt()}/${detector.colours.centreDeg(Cls.BLUE).toInt()}/${detector.colours.centreDeg(Cls.GREEN).toInt()}"

            var leds: IntArray? = null
            if (scanning) {
                val obs = FrameObs(
                    frameIndex++, frame.tNs, frame.exposureNs, frame.skewNs, frame.tracking,
                    frame.pose, frame.intrinsics, ArrayList(blobs),
                )
                recorder?.write(obs)
                leds = pipelineForScan()?.onFrame(obs)
            }

            // Marks: identified LEDs with their number, other bright spots small, glints not at all.
            val a = frame.imageToView
            val counts = IntArray(4)
            val marks = ArrayList<ScanOverlayView.Mark>(blobs.size)
            for ((i, b) in blobs.withIndex()) {
                counts[b.cls]++
                if (b.peak < MARK_MIN_PEAK) continue
                marks.add(
                    ScanOverlayView.Mark(
                        a[0] * b.u + a[1] * b.v + a[2], a[3] * b.u + a[4] * b.v + a[5], b.cls, leds?.get(i) ?: -1,
                    )
                )
            }
            binding.scanOverlay.show(marks)

            processNs += System.nanoTime() - started
            frames++
            val now = System.nanoTime()
            if (now - windowStart > 500_000_000L) {
                fps = frames * 1e9 / (now - windowStart)
                processMs = processNs / 1e6 / frames
                detectMs = detectNs / 1e6 / frames
                detectNs = 0L
                frames = 0
                processNs = 0L
                windowStart = now
            }
            val p = frame.pose
            stats = String.format(
                Locale.US,
                "CPU %dx%d  %.1f fps  %.1f ms (detect %.1f)  dropped %d\n%s\nexposure %.1f ms  skew %.1f ms\nblobs %d  red %d  blue %d  green %d  mixed %d\nposition %.2f %.2f %.2f m",
                frame.width, frame.height, fps, processMs, detectMs, dropped,
                trackingText,
                frame.exposureNs / 1e6, frame.skewNs / 1e6,
                blobs.size, counts[Cls.RED], counts[Cls.BLUE], counts[Cls.GREEN], counts[Cls.AMBIGUOUS],
                p.tx, p.ty, p.tz,
            )
            pool.recycle(frame)
        }
    }

    /**
     * The pipeline of the running scan. It needs the number of LEDs, which the tree reports in
     * its answer to the beacon command, so it is created when that answer is in (or overdue).
     */
    private fun pipelineForScan(): ScanPipeline? {
        pipeline?.let { return it }
        val reported = ChristmasStrip.beaconLeds
        val waited = System.currentTimeMillis() - scanStartedAt
        if (replayFile == null && reported <= 0 && waited < LED_COUNT_WAIT_MS) return null
        val created = ScanPipeline(if (reported > 0) reported else DEFAULT_LEDS, SLOT_MS)
        pipeline = created
        return created
    }

    /** Works out the LED positions every few seconds while the scan runs. */
    private fun solverLoop() {
        while (scanning) {
            try {
                Thread.sleep(SOLVE_EVERY_MS)
            } catch (e: InterruptedException) {
                return
            }
            val current = pipeline ?: continue
            if (!scanning) return
            val result = current.solve()
            solution = result
            // The tree stops blinking the LEDs that are located.
            val mask = ByteArray((current.numLeds + 7) / 8)
            for (i in 0 until current.numLeds) {
                if (result.located[i]) mask[i shr 3] = (mask[i shr 3].toInt() or (1 shl (i and 7))).toByte()
            }
            foundMask = mask
            if (replayFile == null) ChristmasStrip.beaconFound(mask)
            // Nothing left to find: the scan is done.
            if (result.locatedCount == current.numLeds) {
                ui.post { if (scanning) stopScan() }
                return
            }
        }
    }

    // ---------- UI thread ----------

    private val statusUpdater = object : Runnable {
        override fun run() {
            val recording = recorder
            val current = pipeline
            val placed = solution?.locatedCount ?: 0
            val lost = trackingLost
            val silent = scanning && replayFile == null && treeIsSilent()

            // One sentence and one bar say how far the scan is; the note says what to do next.
            binding.scanHeadline.text = when {
                working -> getString(R.string.scan_title_working)
                !scanning -> getString(R.string.scan_title_idle)
                current == null -> getString(R.string.scan_title_starting)
                else -> getString(R.string.scan_title_progress, placed, current.numLeds)
            }
            if (scanning && current != null) {
                binding.scanProgress.max = current.numLeds
                binding.scanProgress.setProgressCompat(placed, true)
                binding.scanProgress.visibility = View.VISIBLE
            } else {
                binding.scanProgress.visibility = View.INVISIBLE
            }
            binding.scanNote.text = when {
                working -> ""
                silent -> getString(R.string.scan_note_silent, ChristmasStrip.currentAddress)
                scanning && lost != null -> getString(R.string.scan_note_lost, reasonText(lost))
                scanning && replayFile != null -> getString(R.string.scan_title_replay)
                scanning -> getString(R.string.scan_note_walk)
                else -> getString(R.string.scan_note_idle)
            }

            if (binding.scanStatus.visibility == View.VISIBLE) {
                binding.scanStatus.text = buildString {
                    append(stats)
                    if (cameraConfigText.isNotEmpty()) append("\ncamera ").append(cameraConfigText)
                    if (recording != null) append("\nrecording frame ").append(recording.frames)
                    if (scanning && replayFile == null) append("\n").append(beaconText())
                }
            }
            ui.postDelayed(this, 250)
        }
    }

    private fun reasonText(reason: TrackingFailureReason): String = when (reason) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "too dark"
        TrackingFailureReason.EXCESSIVE_MOTION -> "moving too fast"
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "nothing distinctive in view"
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "another app uses the camera"
        else -> "still finding its bearings"
    }

    private fun treeIsSilent(): Boolean {
        val sinceStart = System.currentTimeMillis() - scanStartedAt
        val sinceReply = System.currentTimeMillis() - ChristmasStrip.beaconReplyAt
        return sinceStart > 2 * LED_COUNT_WAIT_MS && (ChristmasStrip.beaconReplyAt == 0L || sinceReply > 3 * KEEPALIVE_MS)
    }

    /** A message that is not about the progress of the scan, shown above the controls. */
    private fun say(text: String) {
        binding.scanHint.text = text
        binding.scanHint.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private val keepAlive = object : Runnable {
        override fun run() {
            if (!scanning) return
            sendBeacon()
            // Repeated in case the tree missed it: the messages are not acknowledged.
            foundMask?.let { ChristmasStrip.beaconFound(it) }
            ui.postDelayed(this, KEEPALIVE_MS)
        }
    }

    private fun beaconText(): String {
        val age = System.currentTimeMillis() - ChristmasStrip.beaconReplyAt
        return if (ChristmasStrip.beaconReplyAt == 0L || age > 3 * KEEPALIVE_MS) {
            "TREE DOES NOT ANSWER (${ChristmasStrip.currentAddress})"
        } else {
            "tree ${ChristmasStrip.currentAddress}: ${ChristmasStrip.beaconLeds} LEDs, slot ${ChristmasStrip.beaconSlotMs} ms"
        }
    }

    private fun showLevel() {
        binding.scanLevelLabel.text = getString(R.string.scan_level, level)
    }

    private fun sendBeacon() {
        ChristmasStrip.beaconStart(level, level, level, SLOT_MS)
    }

    private fun startScan() {
        if (session == null) return
        if (replayFile == null && ChristmasStrip.currentAddress.isEmpty()) {
            say(getString(R.string.scan_no_tree))
            return
        }
        val directory = File(filesDir, "scans").apply { mkdirs() }
        val name = if (replayFile != null) {
            "replay_" + replayFile!!.nameWithoutExtension
        } else {
            "scan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        }
        frameIndex = 0
        ChristmasStrip.beaconReplyAt = 0L
        ChristmasStrip.beaconLeds = 0
        pipeline = null
        solution = null
        foundMask = null
        model = null
        binding.scanResult.visibility = View.GONE
        scanStartedAt = System.currentTimeMillis()
        val replay = replayFile
        // A scan may take many minutes; it is only written to disk when asked for.
        recorder = if (replay != null || binding.scanRecordVideo.isChecked) {
            SessionRecorder(
                File(directory, "$name.log.gz"),
                linkedMapOf("version" to 1, "slotMs" to SLOT_MS, "level" to level, "camera" to cameraConfigText.replace(' ', '_')),
            )
        } else {
            null
        }
        if (replay == null && binding.scanRecordVideo.isChecked) {
            try {
                val video = File(directory, "$name.mp4")
                session?.startRecording(
                    RecordingConfig(session).setMp4DatasetUri(Uri.fromFile(video)).setAutoStopOnPause(true)
                )
                videoFile = video
            } catch (e: Exception) {
                Log.e(TAG, "Could not start the video recording", e)
            }
        }
        anchor?.detach()
        anchor = null
        origin = null
        useAnchor = replay == null && videoFile == null
        anchorRequested = true
        scanning = true
        solverThread = Thread({ solverLoop() }, "tree-scan-solver").also { it.start() }
        if (replay == null) {
            sendBeacon()
            ui.postDelayed(keepAlive, KEEPALIVE_MS)
        }
        binding.scanStart.setText(R.string.scan_stop)
        binding.scanRecordVideo.isEnabled = false
        say("")
    }

    private fun stopScan() {
        scanning = false
        ui.removeCallbacks(keepAlive)
        if (replayFile == null) ChristmasStrip.beaconStop()
        val finished = recorder
        recorder = null
        finished?.close()
        if (videoFile != null) {
            try {
                session?.stopRecording()
            } catch (e: Exception) {
                Log.e(TAG, "Could not stop the video recording", e)
            }
            videoFile = null
        }
        binding.scanStart.setText(R.string.scan_start)
        binding.scanRecordVideo.isEnabled = true
        Log.i(TAG, "Scan saved: ${finished?.file} frames=${finished?.frames}")
        solverThread?.interrupt()
        solverThread = null
        val done = pipeline
        if (done == null) return
        working = true
        binding.scanStart.isEnabled = false
        Thread({
            done.finish()
            val result = done.solve()
            val start = done.firstPosition()
            val tree = if (start != null) TreeFrame.build(result.leds, start) else null
            if (tree != null) TreeStore.save(this, tree)
            // What the scan knew about every light, for finding out later why one was missed.
            try {
                File(File(filesDir, "scans").apply { mkdirs() }, "last_scan_report.txt")
                    .writeText("colours red/blue/green at $colourText degrees\n" + done.report())
            } catch (e: Exception) {
                Log.w(TAG, "Could not write the scan report", e)
            }
            ui.post {
                working = false
                solution = result
                model = tree
                binding.scanStart.isEnabled = true
                showResult(tree, result.leds.count { it != null }, done.numLeds)
            }
        }, "tree-scan-finish").start()
    }

    /** Covers the camera with what the scan found: the tree as dots, and what to do with it. */
    private fun showResult(tree: TreeModel?, placed: Int, leds: Int) {
        if (isFinishing || isDestroyed) return
        if (tree == null) {
            binding.scanResultTitle.text = getString(R.string.scan_title_idle)
            binding.scanResultText.text = getString(R.string.scan_result_few, placed, leds)
            binding.scanResultTree.visibility = View.INVISIBLE
            binding.scanUpload.visibility = View.GONE
        } else {
            binding.scanResultTitle.text = getString(R.string.scan_result_title, tree.measuredCount, tree.count)
            binding.scanResultText.text = getString(
                R.string.scan_result_text, tree.count - tree.measuredCount, String.format(Locale.US, "%.2f", tree.heightM),
            )
            binding.scanResultTree.shape = TreeShape.fromModel(tree)
            binding.scanResultTree.effect = null
            binding.scanResultTree.visibility = View.VISIBLE
            binding.scanUpload.visibility = View.VISIBLE
            binding.scanUpload.isEnabled = true
        }
        binding.scanResult.visibility = View.VISIBLE
    }

    /** Sends the finished map to the tree. */
    private fun upload() {
        val tree = model ?: return
        val address = ChristmasStrip.currentAddress
        if (address.isEmpty()) {
            binding.scanResultText.text = getString(R.string.scan_no_tree)
            return
        }
        binding.scanUpload.isEnabled = false
        binding.scanResultText.text = getString(R.string.scan_uploading, address)
        Thread({
            val error = TreeUploader.upload(address, tree)
            ui.post {
                binding.scanUpload.isEnabled = true
                binding.scanResultText.text = error ?: getString(R.string.scan_uploaded, address)
            }
        }, "tree-scan-upload").start()
    }

    /**
     * Debug aid (long press on Start): runs the newest recorded video through the scan again, as if
     * it came from the camera, and saves the result as replay_<name>.log.gz.
     */
    private fun replayNewestVideo() {
        if (scanning) return
        val video = File(filesDir, "scans").listFiles { f -> f.name.endsWith(".mp4") && f.length() > 100_000 }
            ?.maxByOrNull { it.lastModified() }
        if (video == null) {
            say("No recorded video to replay.")
            return
        }
        binding.scanSurface.onPause()
        stopVision()
        val old = session
        session = null
        old?.pause()
        old?.close()
        replayFile = video
        try {
            session = createSession().also { it.resume() }
        } catch (e: Exception) {
            Log.e(TAG, "Could not replay ${video.name}", e)
            say("Could not replay ${video.name}: ${e.message ?: e.javaClass.simpleName}")
            replayFile = null
            return
        }
        renderer.invalidateGeometry()
        binding.scanSurface.onResume()
        startVision()
        startScan()
        say("Replaying ${video.name}")
    }

    private companion object {
        const val TAG = "TreeScan"
        const val CAMERA_REQUEST = 71
        const val SLOT_MS = 133
        const val KEEPALIVE_MS = 4000L
        const val DEFAULT_LEDS = 550
        const val LED_COUNT_WAIT_MS = 1500L
        const val SOLVE_EVERY_MS = 2500L
        /** Dimmer spots are glints, not LEDs; they are recorded but not drawn. */
        const val MARK_MIN_PEAK = 200
    }
}
