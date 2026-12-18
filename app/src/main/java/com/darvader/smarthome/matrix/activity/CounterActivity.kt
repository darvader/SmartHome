package com.darvader.smarthome.matrix.activity

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.databinding.ActivityCounterBinding
import com.darvader.smarthome.matrix.LedMatrix

/** A number on the matrix, counted here or with the push button on the matrix. */
class CounterActivity : AppCompatActivity() {

    lateinit var binding: ActivityCounterBinding
    lateinit var ledMatrix: LedMatrix

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        this.ledMatrix = LedMatrixActivity.ledMatrix
        this.ledMatrix.counterActivity = this
        this.ledMatrix.mode = LedMatrix.Mode.counter
        binding = ActivityCounterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Setting the counter also sends it to the matrix.
        ledMatrix.counter = preferences().getInt("counter", 0)
        showCounter()

        binding.plusCounter.setOnClickListener {
            ledMatrix.plusCounter()
            showCounter()
        }
        binding.minusCounter.setOnClickListener {
            ledMatrix.minusCounter()
            showCounter()
        }
        binding.reset.setOnClickListener {
            ledMatrix.counter = 0
            showCounter()
        }
        binding.detect.setOnClickListener { ledMatrix.detect() }
    }

    private fun preferences() = getSharedPreferences("CounterPrefs", Context.MODE_PRIVATE)

    /** Shows the counter and remembers it for the next time. Call on the UI thread. */
    fun showCounter() {
        binding.counter.text = ledMatrix.counter.toString()
        preferences().edit().putInt("counter", ledMatrix.counter).apply()
    }
}
