package com.darvader.smarthome.matrix.activity

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.databinding.ActivityTimeSampleBinding
import com.darvader.smarthome.ui.chooseOne

/** The clock faces and scenes the matrix can show with the time. */
class TimeActivity : AppCompatActivity() {

    lateinit var binding: ActivityTimeSampleBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTimeSampleBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val ledMatrix = LedMatrixActivity.ledMatrix
        chooseOne(
            listOf(
                binding.time1 to { ledMatrix.startTime1() },
                binding.time2 to { ledMatrix.startTime2() },
                binding.time3 to { ledMatrix.startTime3() },
                binding.time4 to { ledMatrix.startTime4() },
                binding.snow to { ledMatrix.startSnow() },
                binding.csnow to { ledMatrix.startColoredSnow() },
                binding.plasma to { ledMatrix.startPlasma() },
                binding.mandelbrot to { ledMatrix.mandelbrot() },
                binding.gameOfLife to { ledMatrix.gameOfLife() },
                binding.ellipse to { ledMatrix.ellipse() },
                binding.starWars to { ledMatrix.startStarWars() },
                binding.halloween to { ledMatrix.startHalloween() },
                binding.volleyball to { ledMatrix.startVolleyball() },
                binding.christmas to { ledMatrix.startChristmas() },
                binding.batman to { ledMatrix.startBatman() },
                binding.spaceBattle to { ledMatrix.startSpaceBattle() },
                binding.silvester to { ledMatrix.startSilvester() },
                binding.themeShow to { ledMatrix.startThemeShow() },
            )
        )

        binding.brightnessValue.text = binding.brightness.value.toInt().toString()
        binding.brightness.addOnChangeListener { _, value, _ ->
            ledMatrix.changeBrightness(value.toInt())
            binding.brightnessValue.text = value.toInt().toString()
        }
    }
}
