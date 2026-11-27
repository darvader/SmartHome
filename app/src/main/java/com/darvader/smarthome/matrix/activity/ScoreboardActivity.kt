package com.darvader.smarthome.matrix.activity

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.databinding.ActivityScoreboardBinding
import com.darvader.smarthome.matrix.LedMatrix
import com.darvader.smarthome.matrix.livescore.LiveScoreSession
import com.darvader.smarthome.matrix.livescore.Match
import java.util.*
import kotlin.concurrent.schedule


class ScoreboardActivity : AppCompatActivity(), LiveScoreSession.Listener {
    lateinit var ledMatrix : LedMatrix
    private var timer: TimerTask? = null
    private var showingLiveText = false

    abstract class ProgressChangedListener : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    lateinit var binding: ActivityScoreboardBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        this.ledMatrix = LedMatrixActivity.ledMatrix

        binding = ActivityScoreboardBinding.inflate(layoutInflater)
        val view = binding.root
        setContentView(view)


        ledMatrix.scoreboardActivity = this
        binding.pointsUpLeft.setOnClickListener { ledMatrix.pointsLeftUp() }
        binding.pointsDownLeft.setOnClickListener { ledMatrix.pointsLeftDown() }
        binding.pointsUpRight.setOnClickListener { ledMatrix.pointsRightUp() }
        binding.pointsDownRight.setOnClickListener { ledMatrix.pointsRightDown() }
        binding.ballLeft.setOnClickListener { ledMatrix.ballLeft() }
        binding.ballRight.setOnClickListener { ledMatrix.ballRight() }

        binding.resetPoints.setOnClickListener { ledMatrix.clearPoints() }

        binding.setsUpLeft.setOnClickListener { ledMatrix.setsLeftUp() }
        binding.setsDownLeft.setOnClickListener { ledMatrix.setsLeftDown() }
        binding.setsUpRight.setOnClickListener { ledMatrix.setsRightUp() }
        binding.setsDownRight.setOnClickListener { ledMatrix.setsRightDown() }
        binding.switchButton.setOnClickListener { ledMatrix.switch() }
        binding.reconnect.setOnClickListener {
            LiveScoreSession.reconnect()
            ledMatrix.updateScore()
        }

        binding.timeout.setOnClickListener { ledMatrix.timeout() }
        binding.invert.setOnClickListener {
            ledMatrix.invert()
            LiveScoreSession.refreshMatrix()
        }

        binding.reset.setOnClickListener { ledMatrix.reset() }
        binding.off.setOnClickListener { ledMatrix.off() }



        binding.brightness.setOnSeekBarChangeListener(object : ProgressChangedListener() {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                ledMatrix.changeBrightness(progress)
            }
        })
        binding.scrollText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // Text set from the live score was already sent to the matrix by the session
                if (!showingLiveText) ledMatrix.setScrollText(s)
            }

            override fun afterTextChanged(s: Editable?) {
            }
        })

        ledMatrix.startScoreboard()
        LiveScoreSession.init(this)
        LiveScoreSession.addListener(this)
        // While the live score runs, follow its selected match; this keeps running in the background
        if (LiveScoreSession.isRunning && LiveScoreSession.selectedMatchId != null) {
            LiveScoreSession.startDrivingMatrix()
        }
        timer = Timer("informer", true).schedule(1000, 1000 / 1) {
            // While following a live match, LiveScoreSession re-sends the score itself
            if (!LiveScoreSession.isDrivingMatrix) {
                runOnUiThread { ledMatrix.updateScore() }
            }
        }
    }

    /** Shows the followed match (sent to the matrix by [LiveScoreSession]). */
    override fun onMatchChanged(match: Match?) {
        if (match == null || !LiveScoreSession.isDrivingMatrix) return
        val text = LiveScoreSession.scrollText(match)
        runOnUiThread {
            if (binding.scrollText.text.toString() != text) {
                showingLiveText = true
                binding.scrollText.setText(text)
                showingLiveText = false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        timer?.cancel()
        LiveScoreSession.removeListener(this)
        if (ledMatrix.scoreboardActivity === this) ledMatrix.scoreboardActivity = null
    }

}
