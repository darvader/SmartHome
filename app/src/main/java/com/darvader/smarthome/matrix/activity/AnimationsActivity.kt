package com.darvader.smarthome.matrix.activity

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.databinding.ActivityAnimationsBinding
import java.util.Timer
import kotlin.concurrent.schedule

/** Draws a picture that keeps changing and sends every frame to the matrix. */
class AnimationsActivity : AppCompatActivity() {
    private var timer: Timer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityAnimationsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Each redraw computes the next frame and sends it.
        timer = Timer("drawViewUpdater", true).apply {
            schedule(0, 1000 / 10) { binding.animation.postInvalidate() }
        }
    }

    override fun onDestroy() {
        timer?.cancel()
        super.onDestroy()
    }
}
