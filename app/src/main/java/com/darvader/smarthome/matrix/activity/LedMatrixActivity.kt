package com.darvader.smarthome.matrix.activity

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityMatrixBinding
import com.darvader.smarthome.matrix.LedMatrix
import com.darvader.smarthome.ui.DeviceChips
import com.darvader.smarthome.ui.DotPictures
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LedMatrixActivity : AppCompatActivity() {

    companion object {
        var ledMatrix = LedMatrix()
        init {
            SmartHomeActivity.echoServer.register(ledMatrix)
        }
    }

    lateinit var binding: ActivityMatrixBinding
    private lateinit var chips: DeviceChips

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMatrixBinding.inflate(layoutInflater)
        setContentView(binding.root)

        chips = DeviceChips(binding.matrices, binding.matricesNote, getString(R.string.matrix_none)) {
            LedMatrix.matrixAddress = it
        }
        ledMatrix.setActivity(this)
        showMatrices()
        ledMatrix.detect()

        binding.scoreboard.setOnClickListener { startActivity(Intent(this, ScoreboardActivity::class.java)) }
        binding.liveScoreboard.setOnClickListener { startActivity(Intent(this, LiveScoreActivity::class.java)) }
        binding.videoPlayer.setOnClickListener { startActivity(Intent(this, VideoActivity::class.java)) }
        binding.time.setOnClickListener { startActivity(Intent(this, TimeActivity::class.java)) }
        binding.animations.setOnClickListener { startActivity(Intent(this, AnimationsActivity::class.java)) }
        binding.timer.setOnClickListener { startActivity(Intent(this, TimerActivity::class.java)) }
        binding.counter.setOnClickListener { startActivity(Intent(this, CounterActivity::class.java)) }

        binding.detect.setOnClickListener { ledMatrix.detect() }
        binding.broadcast.isChecked = LedMatrix.broadcast
        binding.broadcast.setOnClickListener {
            ledMatrix.broadcast()
            binding.broadcast.isChecked = LedMatrix.broadcast
        }
        binding.off.setOnClickListener { ledMatrix.off() }

        binding.matrixPicture.text = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        showBrightness(binding.brightness.value.toInt())
        binding.brightness.addOnChangeListener { _, value, _ ->
            ledMatrix.changeBrightness(value.toInt())
            showBrightness(value.toInt())
        }
    }

    /** The picture of the matrix dims with the slider, as the matrix does. */
    private fun showBrightness(percent: Int) {
        binding.brightnessValue.text = percent.toString()
        binding.matrixPicture.colour =
            DotPictures.scale(ContextCompat.getColor(this, R.color.matrix_green), 0.25f + 0.75f * percent / 100f)
    }

    /** Shows the matrices found so far. Call on the UI thread. */
    fun showMatrices() = chips.show(ledMatrix.addresses, LedMatrix.matrixAddress)

    override fun onDestroy() {
        super.onDestroy()
        ledMatrix.clearActivity(this)
    }
}
