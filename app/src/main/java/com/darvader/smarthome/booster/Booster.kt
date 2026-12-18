package com.darvader.smarthome.booster

import com.darvader.smarthome.*
import java.net.InetAddress

class Booster(private val boosterActivity: BoosterActivity) : HomeElement {

    companion object {
        var booster1Address = "192.168.0.94"
        var booster2Address = "192.168.0.11"
        val echoClient = SmartHomeActivity.echoClient
    }

    fun off() {
        println("Off called.")
        echoClient.send("off", booster1Address)
    }

    fun off2() {
        println("Off called.")
        echoClient.send("off", booster2Address)
    }

    fun on() {
        println("On called.")
        echoClient.send("on", booster1Address)
    }

    fun on2() {
        println("On called.")
        echoClient.send("on", booster2Address)
    }

    fun status() {
        println("Status called.")
        echoClient.send("status", booster1Address)
    }

    fun status2() {
        println("Status called.")
        echoClient.send("status", booster2Address)
    }

    fun detect() {
        println("Detect called.")
        echoClient.sendBroadCast("Detect")
    }

    fun changeBooster(intensity: Int) {
        println("Turn lamps on: $intensity")
        val msg = "pwm=".toByteArray(Charsets.UTF_8) + intensity.toByte()
        println("pwm=$intensity")
        echoClient.send(msg, booster1Address)
    }

    fun changeBooster2(intensity: Int) {
        println("Turn lamps on: $intensity")
        val msg = "pwm=".toByteArray(Charsets.UTF_8) + intensity.toByte()
        println("pwm=$intensity")
        echoClient.send(msg, booster2Address)
    }

    /** The number [text] starts with, ignoring anything after it. */
    private fun number(text: String): Float? =
        Regex("""^\s*-?\d+(\.\d+)?""").find(text)?.value?.trim()?.toFloatOrNull()

    override fun refresh(address: InetAddress, received: String) {
        if (received.startsWith("statusBooster=")) {
            // "statusBooster=<temperature>,<humidity>,<pwm>", possibly followed by leftovers of an older packet
            val parts = received.substring("statusBooster=".length).split(",")
            if (parts.size < 3) return
            val temp = number(parts[0]) ?: return
            val humidity = number(parts[1]) ?: return
            val pwm = number(parts[2]) ?: return
            println("Temp: $temp; Humidity: $humidity; Pwm: $pwm")
            val which = when (address.hostAddress) {
                booster1Address -> 1
                booster2Address -> 2
                else -> return
            }
            boosterActivity.runOnUiThread { boosterActivity.showStatus(which, temp, humidity, pwm) }
        }
    }

}
