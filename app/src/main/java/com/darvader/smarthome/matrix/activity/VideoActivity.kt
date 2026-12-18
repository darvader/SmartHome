package com.darvader.smarthome.matrix.activity

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.R
import com.darvader.smarthome.databinding.ActivityVideoBinding
import wseemann.media.FFmpegMediaMetadataRetriever
import java.util.Timer
import java.util.TimerTask
import kotlin.concurrent.schedule

/** Picks a video on the phone and plays it on the matrix, one picture per second. */
class VideoActivity : AppCompatActivity() {
    private var timer: TimerTask? = null
    private var chosen: Uri? = null
    @Volatile
    private var closed = false

    lateinit var binding: ActivityVideoBinding

    private val selectVideoResultLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val selectedUri: Uri? = result.data?.data
        if (result.resultCode == RESULT_OK && selectedUri != null) {
            chosen = selectedUri
            binding.videoStatus.setText(R.string.video_ready)
            binding.start.isEnabled = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVideoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.choose.setOnClickListener { openVideo() }
        binding.start.setOnClickListener { chosen?.let { sendToMatrix(it) } }
        // Straight to the picker when the screen is opened, not again after a rotation.
        if (savedInstanceState == null) openVideo()
    }

    /** Reads the pictures in the background, then shows one per second on the matrix, over and over. */
    private fun sendToMatrix(selectedUri: Uri) {
        val ledMatrix = LedMatrixActivity.ledMatrix
        binding.start.isEnabled = false
        binding.choose.isEnabled = false
        timer?.cancel()
        ledMatrix.pictureMode()

        Thread {
            val bitmaps = ArrayList<Bitmap>()
            try {
                val mmr = FFmpegMediaMetadataRetriever()
                mmr.setDataSource(this, selectedUri)
                for (i in 0L..10000L) {
                    if (closed) break
                    val b: Bitmap? = mmr.getScaledFrameAtTime(
                        (i * 30000L) + 3000000,
                        FFmpegMediaMetadataRetriever.OPTION_CLOSEST,
                        128,
                        64
                    )
                    if (b != null) {
                        bitmaps.add(b)
                        if (bitmaps.size % 25 == 0) {
                            val count = bitmaps.size
                            runOnUiThread { binding.videoStatus.text = getString(R.string.video_preparing, count) }
                        }
                    }
                }
                mmr.release()
            } catch (e: Exception) {
                println("Reading the video failed: $e")
            }
            runOnUiThread {
                binding.choose.isEnabled = true
                binding.start.isEnabled = true
                if (closed) return@runOnUiThread
                if (bitmaps.isEmpty()) {
                    binding.videoStatus.setText(R.string.video_empty)
                    return@runOnUiThread
                }
                binding.videoStatus.text = getString(R.string.video_sending, bitmaps.size)
                var i = 0
                timer = Timer("drawViewUpdater", true).schedule(1000, 1000) {
                    ledMatrix.sendBitmap(bitmaps[i++])
                    if (i >= bitmaps.size) i = 0
                }
            }
        }.start()
    }

    private fun openVideo() {
        selectVideoResultLauncher.launch(Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI))
    }

    override fun onDestroy() {
        super.onDestroy()
        closed = true
        timer?.cancel()
    }
}
