package com.darvader.smarthome.circulation

import com.darvader.smarthome.*
import com.darvader.smarthome.ledstrip.LedStrip
import com.darvader.smarthome.livingroomlight.Lights
import java.net.InetAddress

class CirculationPump(private val circulationPumpActivity: CirculationPumpActivity) : HomeElement {

    companion object {
        var circulationAddress = "192.168.0.45"
        val echoClient = SmartHomeActivity.echoClient
    }

    fun off() {
        println("Off called.")
        echoClient.send("off", circulationAddress)
    }

    fun circ5Min() {
            val msg = "duration=".toByteArray(Charsets.UTF_8) + 5.toByte()
            println("duration=5 called")
            Lights.echoClient.send(msg, circulationAddress)
    }

    fun on() {
        println("On called.")
        echoClient.send("on", circulationAddress)
    }

    fun status() {
        println("Status called.")
        echoClient.send("status", circulationAddress)
    }

    fun detect() {
        println("Detect called.")
        LedStrip.echoClient.sendBroadCast("Detect")
    }

    override fun refresh(address: InetAddress, received: String) {
        // Answers arrive on the network thread.
        if (received.startsWith("CirculationOn")) {
            circulationPumpActivity.runOnUiThread { circulationPumpActivity.showRunning(true) }
        }
        if (received.startsWith("CirculationOff")) {
            circulationPumpActivity.runOnUiThread { circulationPumpActivity.showRunning(false) }
        }

    }
}
