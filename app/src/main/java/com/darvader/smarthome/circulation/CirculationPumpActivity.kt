package com.darvader.smarthome.circulation

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityCirculationPumpBinding
import java.util.Timer
import java.util.TimerTask

/** Shows whether the circulation pump runs, and switches it. */
class CirculationPumpActivity : AppCompatActivity() {
    val circulationPump = CirculationPump(this)

    lateinit var binding: ActivityCirculationPumpBinding
    private val timer = Timer()
    private val handler = Handler(Looper.getMainLooper())
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCirculationPumpBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SmartHomeActivity.echoServer.register(circulationPump)

        binding.on.setOnClickListener { circulationPump.on() }
        binding.off.setOnClickListener { circulationPump.off() }
        binding.circ5Min.setOnClickListener { circulationPump.circ5Min() }

        // The pump is asked every five seconds; its answer arrives in showRunning().
        timer.scheduleAtFixedRate(object : TimerTask() {
            override fun run() {
                circulationPump.status()
            }
        }, 0, 5000)
        handler.postDelayed({ if (!answered) showSilent() }, 8000)
    }

    /** The pump has answered. Call on the UI thread. */
    fun showRunning(running: Boolean) {
        answered = true
        binding.pumpPicture.running = running
        binding.pumpStatus.setText(if (running) R.string.pump_running else R.string.pump_stopped)
        binding.pumpNote.text = ""
    }

    private fun showSilent() {
        binding.pumpPicture.running = null
        binding.pumpStatus.setText(R.string.pump_silent)
        binding.pumpNote.text = getString(R.string.pump_silent_note, CirculationPump.circulationAddress)
    }

    override fun onDestroy() {
        timer.cancel()
        handler.removeCallbacksAndMessages(null)
        SmartHomeActivity.echoServer.unregister(circulationPump)
        super.onDestroy()
    }
}
