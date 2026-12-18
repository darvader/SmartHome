package com.darvader.smarthome.matrix.activity

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.databinding.ActivityTimerBinding
import com.darvader.smarthome.matrix.LedMatrix
import java.util.Locale

/** Sets and runs the countdown on the matrix. */
class TimerActivity : AppCompatActivity() {
    private lateinit var ledMatrix: LedMatrix
    lateinit var binding: ActivityTimerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTimerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        this.ledMatrix = LedMatrixActivity.ledMatrix
        showTime()

        binding.minutesSlider.addOnChangeListener { _, _, fromUser ->
            showTime()
            if (fromUser) ledMatrix.setTime(totalSeconds())
        }
        binding.secondsSlider.addOnChangeListener { _, _, fromUser ->
            showTime()
            if (fromUser) ledMatrix.setTime(totalSeconds())
        }

        binding.start.setOnClickListener { ledMatrix.startTimer() }
        binding.pause.setOnClickListener { ledMatrix.pauseTimer() }
        // Back to the chosen time, stopped.
        binding.reset.setOnClickListener {
            ledMatrix.pauseTimer()
            ledMatrix.setTime(totalSeconds())
        }
    }

    private fun totalSeconds() = binding.minutesSlider.value.toInt() * 60 + binding.secondsSlider.value.toInt()

    private fun showTime() {
        val minutes = binding.minutesSlider.value.toInt()
        val seconds = binding.secondsSlider.value.toInt()
        binding.minutesSliderValue.text = minutes.toString()
        binding.secondsSliderValue.text = seconds.toString()
        binding.timeValue.text = String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
