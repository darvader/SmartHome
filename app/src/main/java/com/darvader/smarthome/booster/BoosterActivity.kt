package com.darvader.smarthome.booster

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityBoosterBinding
import java.util.Locale
import java.util.Timer
import java.util.TimerTask

/** The two boosters: what they measure, and their power. */
class BoosterActivity : AppCompatActivity() {
    val booster = Booster(this)

    lateinit var binding: ActivityBoosterBinding
    private val timer = Timer()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBoosterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SmartHomeActivity.echoServer.register(booster)

        binding.address1.text = Booster.booster1Address
        binding.address2.text = Booster.booster2Address

        binding.on.setOnClickListener { booster.on() }
        binding.off.setOnClickListener { booster.off() }
        binding.boosterBarValue.text = binding.boosterBar.value.toInt().toString()
        binding.boosterBar.addOnChangeListener { _, value, _ ->
            booster.changeBooster(value.toInt())
            binding.boosterBarValue.text = value.toInt().toString()
        }

        binding.on2.setOnClickListener { booster.on2() }
        binding.off2.setOnClickListener { booster.off2() }
        binding.boosterBar2Value.text = binding.boosterBar2.value.toInt().toString()
        binding.boosterBar2.addOnChangeListener { _, value, _ ->
            booster.changeBooster2(value.toInt())
            binding.boosterBar2Value.text = value.toInt().toString()
        }

        // Both are asked every five seconds; their answers arrive in showStatus().
        timer.schedule(object : TimerTask() {
            override fun run() {
                booster.status()
                booster.status2()
            }
        }, 0, 5000)
    }

    /** A booster has answered. Call on the UI thread. */
    fun showStatus(which: Int, temperature: Float, humidity: Float, pwm: Float) {
        val temperatureText = getString(R.string.booster_degrees, String.format(Locale.US, "%.1f", temperature))
        val humidityText = getString(R.string.booster_percent, String.format(Locale.US, "%.0f", humidity))
        val powerText = String.format(Locale.US, "%.0f", pwm)
        if (which == 1) {
            binding.temperature1.text = temperatureText
            binding.humidity1.text = humidityText
            binding.power1.text = powerText
            binding.status1.visibility = View.GONE
        } else {
            binding.temperature2.text = temperatureText
            binding.humidity2.text = humidityText
            binding.power2.text = powerText
            binding.status2.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        timer.cancel()
        SmartHomeActivity.echoServer.unregister(booster)
        super.onDestroy()
    }
}
