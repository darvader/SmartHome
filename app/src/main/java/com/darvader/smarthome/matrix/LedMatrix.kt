package com.darvader.smarthome.matrix

import android.graphics.Bitmap
import android.widget.Button
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.Constraints
import androidx.core.graphics.get
import com.darvader.smarthome.HomeElement
import com.darvader.smarthome.matrix.activity.ScoreboardActivity
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.matrix.activity.CounterActivity
import com.darvader.smarthome.matrix.activity.LedMatrixActivity
import com.darvader.smarthome.matrix.livescore.LiveScoreSession
import java.net.InetAddress

class LedMatrix(): HomeElement {
    companion object {
        var matrixAddress = ""
        val echoClient = SmartHomeActivity.echoClient
        val buttonAddresses = ArrayList<String>()
        public var broadcast = false
    }

    lateinit var counterActivity: CounterActivity
    private lateinit var ledMatrixActivity: LedMatrixActivity
    private val addresses = java.util.ArrayList<String>()
    private var time: Int = 0
    var invert = true
    var switch = false
    private var timeoutThread: Thread? = null
    var pointsLeft: Byte = 0
    var pointsRight: Byte = 0
    var setsLeft: Byte = 0
    var setsRight: Byte = 0
    var leftTeamServes: Byte = 1
    var scoreboardActivity: ScoreboardActivity? = null
    private var buttonCounter = 1
    private val buttons = java.util.ArrayList<Button>()


    fun detect() {
        println("Detect called.")
        val start = System.currentTimeMillis()
        echoClient.sendBroadCast("Detect")
    }

    /** Mirrors the score on the scoreboard screen, if open. May be called from any thread. */
    private fun updateText() {
        val activity = scoreboardActivity ?: return
        val points = "${pointsLeft.toString().padStart(2, '0')}:${pointsRight.toString().padStart(2, '0')}"
        val sets = "$setsLeft:$setsRight"
        val leftServes = leftTeamServes == 1.toByte()
        activity.runOnUiThread {
            activity.binding.points.text = points
            activity.binding.sets.text = sets
            // Serving team bright orange, the other dark gray
            activity.binding.ballLeft.setBackgroundColor(if (leftServes) 0xFFFF9800.toInt() else 0xFF2C2C2C.toInt())
            activity.binding.ballRight.setBackgroundColor(if (leftServes) 0xFF2C2C2C.toInt() else 0xFFFF9800.toInt())
        }
    }

    override fun refresh(address: InetAddress, received: String) {
        val hostAddress = address.hostAddress
        if (received.startsWith("LedMatrix")) {
            if (!addresses.contains(hostAddress)) {
                addresses.add(hostAddress)
                ledMatrixActivity.runOnUiThread { addButton(hostAddress) }
            }
        }
        if (received.startsWith("PushButton")) {
            buttonAddresses += address.hostAddress
        }
        if (received.startsWith("ButtonPressed")) {
            handleButtonPressed()
        }
    }

    fun updateScore() {
        updateText()
        if (invert)
            send("updateScore=${pointsRight.toChar()}${pointsLeft.toChar()}${setsRight.toChar()}${setsLeft.toChar()}${(1-leftTeamServes).toChar()}")
        else
            send("updateScore=${pointsLeft.toChar()}${pointsRight.toChar()}${setsLeft.toChar()}${setsRight.toChar()}${leftTeamServes.toChar()}")
    }

    fun pointsLeftUp() {
        if (pointsLeft >= 99) return
        pointsLeft++
        leftTeamServes = 1
        updateScore()
    }

    fun pointsLeftDown() {
        updateText()
        if (pointsLeft <= 0) return
        pointsLeft--
        leftTeamServes = 0
        updateScore()
    }

    fun pointsRightUp() {
        if (pointsRight >= 99) return
        pointsRight++;
        leftTeamServes = 0
        updateScore()
    }

    fun pointsRightDown() {
        if (pointsRight <= 0) return
        pointsRight--;
        leftTeamServes = 1
        updateScore()
    }

    fun ballLeft() {
        leftTeamServes = 1
        updateScore()
    }

    fun ballRight() {
        leftTeamServes = 0
        updateScore()
    }

    fun clearPoints() {
        pointsLeft = 0
        pointsRight = 0
        leftTeamServes = 1
        updateScore()
    }

    fun reset() {
        pointsLeft = 0
        pointsRight = 0
        setsLeft = 0
        setsRight = 0
        leftTeamServes = 0
        updateScore()
    }

    fun send(message: String) {
        if (broadcast)
            echoClient.sendBroadCast(message)
        else
            echoClient.send(message, matrixAddress)
    }

    fun send(message: ByteArray) {
        if (broadcast)
            echoClient.sendBroadCast(message)
        else
            echoClient.send(message, matrixAddress)
    }

    /** Another theme replaces the scoreboard: end the live score, otherwise it overwrites the theme every second. */
    private fun sendOtherTheme(message: String) {
        LiveScoreSession.finish()
        send(message)
    }

    private fun sendOtherTheme(message: ByteArray) {
        LiveScoreSession.finish()
        send(message)
    }

    fun off() {
        sendOtherTheme("off")
    }

    fun broadcast() {
        broadcast = !broadcast
    }

    fun setsLeftUp() {
        if (setsLeft >= 9) return
        setsLeft++
        updateScore()
    }

    fun setsLeftDown() {
        if (setsLeft <= 0) return
        setsLeft--
        updateScore()
    }

    fun setsRightUp() {
        if (setsRight >= 9) return
        setsRight++
        updateScore()
    }

    fun setsRightDown() {
        if (setsRight <= 0) return
        setsRight--
        updateScore()
    }

    fun switch() {
        this.switch = !this.switch
        pointsLeft = pointsRight.also { pointsRight = pointsLeft }
        setsLeft = setsRight.also { setsRight = setsLeft }
        if (leftTeamServes == 0.toByte()) {
            leftTeamServes = 1
        } else if (leftTeamServes == 1.toByte()) {
            leftTeamServes = 0
        }
        updateScore()
    }

    fun timeout() {
        send("timeout")
        // Show the timeout bar and text when timeout starts
        scoreboardActivity?.runOnUiThread {
            scoreboardActivity?.binding?.timeoutBar?.visibility = android.view.View.VISIBLE
            scoreboardActivity?.binding?.timeoutText?.visibility = android.view.View.VISIBLE
        }

        Thread {
            val start = System.currentTimeMillis()
            var elapsed = System.currentTimeMillis() - start
            while (elapsed < 30000) {
                elapsed = System.currentTimeMillis() - start
                val remainingSeconds = 30 - (elapsed / 1000).toInt()
                scoreboardActivity?.runOnUiThread {
                    scoreboardActivity?.binding?.timeoutBar?.progress = (elapsed / 30000.0 * 100).toInt()
                    scoreboardActivity?.binding?.timeoutText?.text = "Timeout: ${remainingSeconds}s"
                }
                Thread.sleep(100)
            }
            scoreboardActivity?.runOnUiThread {
                scoreboardActivity?.binding?.timeoutBar?.progress = 0
                scoreboardActivity?.binding?.timeoutText?.text = "Timeout: 0s"
                // Hide the timeout bar and text when timeout is finished
                scoreboardActivity?.binding?.timeoutBar?.visibility = android.view.View.GONE
                scoreboardActivity?.binding?.timeoutText?.visibility = android.view.View.GONE
            }
        }.start()

    }

    fun setScrollText(s: CharSequence?) {
        if (s!!.length <= 1) return
        send("scrollText=$s")
    }

    fun startTime1() {
        sendOtherTheme("time1")
    }

    fun startTime2() {
        sendOtherTheme("time2")
    }

    fun startTime3() {
        sendOtherTheme("time3")
    }

    fun startTime4() {
        sendOtherTheme("time4")
    }

    fun startStarWars() {
        sendOtherTheme("timeStarWars")
    }

    fun startHalloween() {
        sendOtherTheme("timeHalloween")
    }

    fun startVolleyball() {
        sendOtherTheme("timeVolleyball")
    }

    fun startSnow() {
        sendOtherTheme("timeSnow")
    }

    fun startColoredSnow() {
        sendOtherTheme("timeColoredSnow")
    }

    fun startPlasma() {
        sendOtherTheme("timePlasma")
    }

    fun startScoreboard() {
        send("scoreboard")
    }

    fun mandelbrot() {
        sendOtherTheme("mandelbrot")
    }

    fun gameOfLife() {
        sendOtherTheme("timeGameOfLife")
    }

    fun ellipse() {
        sendOtherTheme("timeEllipse")
    }

    fun changeBrightness(brightness: Int) {
        send("brightness=${brightness.toChar()}")
    }

    fun invert() {
        invert = !invert
        updateScore()
    }

    fun pictureMode() {
        sendOtherTheme("picture")
    }

    fun convertRGBto565(c: Int): Int {
        val red = (c shr 16) and 0xFF
        val green = (c shr 8) and 0xFF
        val blue = c and 0xFF

        val b =  (blue  shr 3)        and 0x001F
        val g = ((green shr 2) shl  5) and 0x07E0 // not <
        val r = ((red   shr 3) shl 11) and 0xF800 // not <

        return (r or g or b);
    }



    fun sendBitmap(bitmap: Bitmap) {
        var byteArray = ByteArray(128 * 64 * 3)
        var i = 0
        for (x in 0 until 128) {
            for (y in 0 until 64) {
                if (x >= bitmap.width || y >= bitmap.height) {
                    byteArray[i++] = 0
                    byteArray[i++] = 0
                    byteArray[i++] = 0
                    continue
                }
                val c = bitmap.get(x, y)
                // val color = convertRGBto565(c)

                byteArray[i++] = (c shr 16).toByte()
                byteArray[i++] = (c shr 8).toByte()
                byteArray[i++] = (c and 0xff).toByte()
            }
        }
        echoClient.sendTcp(byteArray, matrixAddress)
        println("Bitmap send.")
    }

    enum class Mode {
        timer, stopWatch, counter;
    }

    fun setTime(time: Int) {
        this.time = time
        val highChar = (time shr 8).toByte()
        val lowChar = (time and 0xff).toByte()
        val bytes = "timer=".toByteArray(Charsets.UTF_8) + highChar + lowChar
        sendOtherTheme(bytes)
        var mode = Mode.timer

        println("Timer send with highchar: ${highChar} and lowChar: ${lowChar}")
    }

    fun startTimer() {
        mode = Mode.timer
        sendOtherTheme("timerStart")
    }

    fun pauseTimer() {
        send("timerPause")
    }

    fun stopWatch() {
        mode = Mode.stopWatch
        sendOtherTheme("stopWatch")
    }

    fun stopWatchStart() {
        send("stopWatchStart")
    }

    fun stopWatchStop() {
        send("stopWatchStop")
    }

    fun plusCounter() {
        counter++;
        sendCounter()
    }

    private fun sendCounter() {
        val highChar = (counter shr 8).toByte()
        val lowChar = (counter and 0xff).toByte()
        val bytes = "counter=".toByteArray(Charsets.UTF_8) + highChar + lowChar
        sendOtherTheme(bytes)
    }

    fun minusCounter() {
        counter--;
        if (counter<0) counter = 0
        sendCounter()
    }

    fun resetCounter() {
        counter=0;
        sendCounter()
    }

    var counter = 0
        set(value) {
            field = value
            sendCounter()
        }
    var buttonPressedNr = 0;
    var mode = Mode.timer

    private fun handleButtonPressed() {
        if (mode == Mode.timer) {
            if (buttonPressedNr % 2 == 0)
                startTimer()
            else
                pauseTimer()
        } else if (mode == Mode.stopWatch) {
            if (buttonPressedNr % 2 == 0)
                stopWatchStart()
            else
                stopWatchStop()
        } else if (mode == Mode.counter) {
            plusCounter()
            counterActivity.runOnUiThread{ counterActivity.binding.counter.text = counter.toString()}
        }
        buttonPressedNr++;

    }

    private fun addButton(address: String) {
        //set the properties for button
        val button = Button(ledMatrixActivity)
        button.layoutParams = Constraints.LayoutParams(Constraints.LayoutParams.WRAP_CONTENT, Constraints.LayoutParams.WRAP_CONTENT)
        button.text = address.substring(address.length - 3)
        button.id = buttonCounter++
        button.setOnClickListener {
            matrixAddress = address
        }

        matrixAddress = address
        val layoutParams = button.layoutParams as ConstraintLayout.LayoutParams
        val size = buttons.size
        if (size == 0) {
            layoutParams.topToBottom = ledMatrixActivity.binding.timer.id
        } else {
            if (size>=4) {
                layoutParams.topToBottom = buttons[size - 4].id
                layoutParams.leftToLeft = buttons[size - 4].id
            }
            else {
                layoutParams.topToBottom = ledMatrixActivity.binding.timer.id
                layoutParams.leftToRight = buttons[size - 1].id
            }
        }
        //button.layoutParams = ConstraintLayout.LayoutParams(20, 10)
        this.buttons.add(button)

        //add button to the layout
        ledMatrixActivity.binding.mainLayout.addView(button)
    }

    fun setActivity(ledMatrixActivity: LedMatrixActivity) {
        this.ledMatrixActivity = ledMatrixActivity
    }
}
