package com.darvader.smarthome.ledstrip

import com.darvader.smarthome.*
import java.net.InetAddress
import java.util.ArrayList

class LedStrip(private val ledStripActivity: LedStripActivity): HomeElement {

    companion object {
        fun createColors(r: Int, g: Int, b: Int): ByteArray {
            val colors = ByteArray(3 * 12)
            for (i in 0 until colors.size / 3) {
                colors[i * 3] = r.toByte()
                colors[i * 3 + 1] = g.toByte()
                colors[i * 3 + 2] = b.toByte()
            }

            return colors
        }

        fun createColors(r: Byte, g: Byte, b: Byte, w: Byte): ByteArray {
            val colors = ByteArray(4 * 12)
            for (i in 0 until colors.size / 4) {
                colors[i * 4] = r
                colors[i * 4 + 1] = g
                colors[i * 4 + 2] = b
                colors[i * 4 + 3] = w
            }

            return colors
        }

        fun createColors(r: Int, g: Int, b: Int, r2: Int, g2: Int, b2: Int): ByteArray {
            val colors = ByteArray(3 * 12)
            for (i in 0 until colors.size /6) {
                colors[i * 3] = r.toByte()
                colors[i * 3 + 1] = g.toByte()
                colors[i * 3 + 2] = b.toByte()
            }
            for (i in colors.size / 6  until colors.size / 3) {
                colors[i * 3] = r2.toByte()
                colors[i * 3 + 1] = g2.toByte()
                colors[i * 3 + 2] = b2.toByte()
            }

            return colors

        }

        var currentAddress = ""
        val echoClient = SmartHomeActivity.echoClient
    }

    private var red: Byte = 0
    private var green: Byte = 0
    private var blue: Byte = 0
    private var white: Byte = 0
    /** The strips that answered the search. Changed on the UI thread only. */
    val addresses = ArrayList<String>()

    fun detect() {
        println("Detect called.")
        echoClient.sendBroadCast("Detect")
    }
    fun seven() {
        println("Seven called.")
        echoClient.send("seven", currentAddress)
    }
    fun white() {
        println("White called.")
        echoClient.send("white", currentAddress)
    }
    fun dot() {
        println("Dot called.")
        echoClient.send("dot", currentAddress)
    }
    fun rain() {
        println("Rain called.")
        echoClient.send("rain", currentAddress)
    }
    fun rainbow() {
        println("Rainbow called.")
        echoClient.send("rainbow", currentAddress)
    }

    fun off() {
        println("Off called.")
        echoClient.send("off", currentAddress)
    }

    fun changeRed(red: Byte) {
        this.red = red
        val colors = createColors(red, green, blue, white)
        echoClient.send(colors, currentAddress)
    }

    fun changeGreen(green: Byte) {
        this.green = green
        val colors = createColors(red, green, blue, white)
        echoClient.send(colors, currentAddress)
    }

    fun changeBlue(blue: Byte) {
        this.blue = blue
        val colors = createColors(red, green, blue, white)
        echoClient.send(colors, currentAddress)
    }

    fun changeWhite(white: Byte) {
        this.white = white
        val colors = createColors(red, green, blue, white)
        echoClient.send(colors, currentAddress)
    }

    fun changeDivisor(divisor: Int) {
        var divi = divisor
        if (divi == 0)
            divi = 1
        echoClient.send("divide=" + divi.toChar(), currentAddress)
    }

    fun changeSpeed(speed: Int) {
        echoClient.send("speed=" + speed.toChar(), currentAddress)
    }

    fun fft() {
        println("fft.")
        echoClient.send("fft", currentAddress)
    }

    fun fftRow() {
        println("fftRow.")
        echoClient.send("fftRow", currentAddress)
    }


    fun fftRowRemote() {
        println("fftRowRemote.")
        echoClient.send("fftRowRemote", currentAddress)
    }

    fun fftRemote() {
        echoClient.send("remoteFFT", currentAddress)
    }

    override fun refresh(address: InetAddress, received: String) {
        val hostAddress = address.hostAddress
        if (received.startsWith("LedStrip")) {
            ledStripActivity.runOnUiThread {
                if (!addresses.contains(hostAddress)) {
                    addresses.add(hostAddress)
                    ledStripActivity.showStrips()
                }
            }
        }
    }
}
