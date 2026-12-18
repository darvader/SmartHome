package com.darvader.smarthome.ledstrip

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityLedStripBinding
import com.darvader.smarthome.ui.DeviceChips
import com.darvader.smarthome.ui.DotPictures
import com.darvader.smarthome.ui.chooseOne
import com.darvader.smarthome.ui.show
import com.google.android.material.slider.Slider
import kotlin.math.pow
import kotlin.math.roundToInt

/** Colour, effect and music for one LED strip. */
class LedStripActivity : AppCompatActivity() {

    val ledStrip = LedStrip(this)

    lateinit var binding: ActivityLedStripBinding
    private lateinit var chips: DeviceChips

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLedStripBinding.inflate(layoutInflater)
        setContentView(binding.root)

        chips = DeviceChips(binding.strips, binding.stripsNote, getString(R.string.strip_none)) {
            LedStrip.currentAddress = it
            showStrips()
        }
        SmartHomeActivity.echoServer.register(ledStrip)
        showStrips()

        binding.detect.setOnClickListener { ledStrip.detect() }
        binding.off.setOnClickListener { ledStrip.off() }
        chooseOne(
            listOf(
                binding.seven to { ledStrip.seven() },
                binding.white to { ledStrip.white() },
                binding.dot to { ledStrip.dot() },
                binding.rain to { ledStrip.rain() },
                binding.rainbow to { ledStrip.rainbow() },
                binding.fft to { ledStrip.fft() },
                binding.fftRow to { ledStrip.fftRow() },
            )
        )
        binding.fftRowRemote.setOnClickListener {
            ledStrip.fftRowRemote()
            startActivity(Intent(this, FFTLed::class.java))
        }
        binding.fftRemote.setOnClickListener {
            ledStrip.fftRemote()
            startActivity(Intent(this, FFTLed::class.java))
        }

        colour(binding.redSeekBar) { ledStrip.changeRed(it.toByte()) }
        colour(binding.greenSeekBar) { ledStrip.changeGreen(it.toByte()) }
        colour(binding.blueSeekBar) { ledStrip.changeBlue(it.toByte()) }
        colour(binding.whiteSeekBar) { ledStrip.changeWhite(it.toByte()) }
        showColour()

        binding.divisorValue.text = binding.divisor.value.toInt().toString()
        binding.divisor.addOnChangeListener { _, value, _ ->
            ledStrip.changeDivisor(value.toInt())
            binding.divisorValue.text = value.toInt().toString()
        }
        binding.speedValue.text = binding.speed.value.toInt().toString()
        binding.speed.addOnChangeListener { _, value, _ ->
            ledStrip.changeSpeed(value.toInt())
            binding.speedValue.text = value.toInt().toString()
        }
        ledStrip.detect()
    }

    private fun colour(slider: Slider, send: (Int) -> Unit) {
        slider.addOnChangeListener { _, value, _ ->
            send(value.toInt())
            showColour()
        }
    }

    /** The row of dots shows the colour the four sliders mix. */
    private fun showColour() {
        val r = binding.redSeekBar.value.toInt()
        val g = binding.greenSeekBar.value.toInt()
        val b = binding.blueSeekBar.value.toInt()
        val w = binding.whiteSeekBar.value.toInt()
        binding.redSeekBarValue.text = r.toString()
        binding.greenSeekBarValue.text = g.toString()
        binding.blueSeekBarValue.text = b.toString()
        binding.whiteSeekBarValue.text = w.toString()
        // LEDs are far brighter than a screen at low levels, so the picture is lifted.
        fun seen(v: Int) = ((minOf(255, v + w) / 255.0).pow(0.5) * 255).roundToInt()
        val mixed = if (r + g + b + w == 0) 0 else Color.rgb(seen(r), seen(g), seen(b))
        binding.stripPicture.show(DotPictures.line(mixed, 20))
    }

    /** Shows the strips found so far and warns while none is chosen. Call on the UI thread. */
    fun showStrips() {
        chips.show(ledStrip.addresses, LedStrip.currentAddress)
    }

    override fun onDestroy() {
        super.onDestroy()
        SmartHomeActivity.echoServer.unregister(ledStrip)
    }
}
