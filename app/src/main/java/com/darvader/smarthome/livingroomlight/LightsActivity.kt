package com.darvader.smarthome.livingroomlight

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityLightsBinding
import com.darvader.smarthome.ui.DotMatrixView
import com.darvader.smarthome.ui.DotPictures
import com.darvader.smarthome.ui.show
import kotlin.math.roundToInt

/** The lamps of the house: how many burn in the living room, and two dimmable lights. */
class LightsActivity : AppCompatActivity() {
    val lights = Lights()

    private lateinit var binding: ActivityLightsBinding
    private val gold by lazy { ContextCompat.getColor(this, R.color.lamp_gold) }
    private val dark by lazy { ContextCompat.getColor(this, R.color.night_line) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLightsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.numLamps.addOnChangeListener { _, value, _ ->
            lights.turnLivLightsOn(value.toInt())
            showLivingRoom()
        }
        showLivingRoom()

        binding.kitchenLightSwitch.setOnClickListener {
            lights.switchKitchenLight()
            showKitchen()
        }
        binding.kitchenLightDimmer.addOnChangeListener { _, value, _ ->
            lights.changeKitchen(value.toInt())
            showKitchen()
        }
        showKitchen()

        binding.bedLightSwitch.setOnClickListener {
            lights.switchBedLight()
            showBed()
        }
        binding.bedLightDimmer.addOnChangeListener { _, value, _ ->
            lights.changeBed(value.toInt())
            showBed()
        }
        showBed()

        binding.detect.setOnClickListener { lights.detect() }
        lights.onFound = { runOnUiThread { showFound() } }
        SmartHomeActivity.echoServer.register(lights)
        showFound()
        lights.detect()
    }

    private fun showLivingRoom() {
        val on = binding.numLamps.value.toInt()
        binding.numLampsValue.text = on.toString()
        binding.numLampsPicture.show(DotPictures.lamps(gold, on, 10))
    }

    private fun showKitchen() =
        showLamp(binding.kitchenPicture, binding.kitchenLightSwitch.isChecked, binding.kitchenLightDimmer.value, binding.kitchenLightDimmerValue)

    private fun showBed() =
        showLamp(binding.bedPicture, binding.bedLightSwitch.isChecked, binding.bedLightDimmer.value, binding.bedLightDimmerValue)

    /** A small lamp that glows as bright as its slider says, and stays dark while switched off. */
    private fun showLamp(picture: DotMatrixView, on: Boolean, level: Float, value: android.widget.TextView) {
        value.text = getString(R.string.percent, (level / 255f * 100f).roundToInt())
        picture.show(if (on) DotPictures.lamp(gold, 0.3f + 0.7f * level / 255f) else DotPictures.lamp(dark, 1f))
    }

    /** Says which lamps have not answered the search yet. */
    private fun showFound() {
        binding.livingRoomStatus.visibility = if (Lights.livLampAddress.isEmpty()) View.VISIBLE else View.GONE
        binding.kitchenStatus.visibility = if (Lights.kitchenLightAddress.isEmpty()) View.VISIBLE else View.GONE
        binding.bedStatus.visibility = if (Lights.bedLightAddress.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        super.onDestroy()
        lights.onFound = null
        SmartHomeActivity.echoServer.unregister(lights)
    }
}
