package com.darvader.smarthome.ledstrip.christmas

import android.opengl.GLES30
import android.util.Log
import com.darvader.smarthome.HomeElement
import com.darvader.smarthome.SmartHomeActivity
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

// number of coordinates per vertex in this array
class ChristmasStrip() : HomeElement {
    companion object {
        fun loadShader(type: Int, shaderCode: String): Int {

            // create a vertex shader type (GLES30.GL_VERTEX_SHADER)
            // or a fragment shader type (GLES30.GL_FRAGMENT_SHADER)
            return GLES30.glCreateShader(type).also { shader ->

                // add the source code to the shader and compile it
                GLES30.glShaderSource(shader, shaderCode)
                GLES30.glCompileShader(shader)
            }
        }
        var coords = floatArrayOf(     // in counterclockwise order:
            0.0f, 0.622008459f, 0.0f,      // top
            -0.5f, -0.311004243f, 0.0f,    // bottom left
            -0.5f, -0.311004243f, 0.0f,    // bottom left
            0.5f, -0.311004243f, 0.0f,      // bottom right
            0.5f, -0.311004243f, 0.0f,      // bottom right
            0.0f, 0.622008459f, 0.0f      // top
        )
        var dirty = false
        var currentAddress = ""
        val echoClient = SmartHomeActivity.echoClient

        const val PREFERENCES = "christmasTree"
        const val PREFERENCE_ADDRESS = "address"

        // Last "calib:<leds>:<slotMs>" answer of the tree to a scan beacon command.
        @Volatile var beaconLeds = 0
        @Volatile var beaconSlotMs = 0
        @Volatile var beaconReplyAt = 0L

        /**
         * Starts the scan beacon on the tree, or keeps it running: the tree stops it by itself
         * a minute after the last call. Levels are 0..255 per colour.
         */
        fun beaconStart(red: Int, green: Int, blue: Int, slotMs: Int) {
            if (currentAddress.isEmpty()) return
            val message = "calibStart=".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(red.toByte(), green.toByte(), blue.toByte(), slotMs.toByte())
            echoClient.send(message, currentAddress)
        }

        /**
         * Tells the tree which LEDs the scan has located (bit i & 7 of byte i / 8 for LED i);
         * those stop blinking, so the ones still blinking are the ones left to find.
         */
        fun beaconFound(mask: ByteArray) {
            if (currentAddress.isEmpty()) return
            echoClient.send("calibFound=".toByteArray(Charsets.US_ASCII) + mask, currentAddress)
        }

        fun beaconStop() {
            echoClient.send("calibStop", currentAddress)
        }
    }

    lateinit var christmasTreeActivity: ChristmasTreeActivity

    /** Controllers that answered the search so far. */
    val addresses = ArrayList<String>()

    override fun refresh(address: InetAddress, received: String) {
        val hostAddress = address.hostAddress ?: return
        if (received.startsWith("LedStrip")) {
            if (!::christmasTreeActivity.isInitialized) return
            // The list is only touched on the UI thread, where the tree screen reads it.
            christmasTreeActivity.runOnUiThread {
                if (!addresses.contains(hostAddress)) addresses.add(hostAddress)
                if (!christmasTreeActivity.isDestroyed) christmasTreeActivity.addController(hostAddress)
            }
        } else if (received.startsWith("calib:")) {
            val parts = received.trim().split(':')
            if (parts.size >= 3) {
                beaconLeds = parts[1].toIntOrNull() ?: 0
                beaconSlotMs = parts[2].toIntOrNull() ?: 0
                beaconReplyAt = System.currentTimeMillis()
            }
        }
    }

    /** Selects the strip that was picked the last time, if any. */
    fun restoreAddress() {
        if (ChristmasStrip.currentAddress.isNotEmpty()) return
        ChristmasStrip.currentAddress = christmasTreeActivity
            .getSharedPreferences(PREFERENCES, android.content.Context.MODE_PRIVATE)
            .getString(PREFERENCE_ADDRESS, "") ?: ""
    }

    /** Switches the tree's lights off. */
    fun off() {
        echoClient.send("off", ChristmasStrip.currentAddress)
    }

    /** Starts an effect by its command name: one of the 3D effects or an older Christmas one. */
    fun treeEffect(command: String) {
        echoClient.send(command, ChristmasStrip.currentAddress)
    }

    /** Sets the pace of the running effect: the controller's wait time, 1 (fast) to 100 (slow). */
    fun treeSpeed(waitTime: Int) {
        echoClient.send("speed=".toByteArray() + waitTime.coerceIn(1, 100).toByte(), ChristmasStrip.currentAddress)
    }

    /**
     * Sets how many bands, arms or particles the running effect shows, 1 to 10. For lettering it
     * is the direction the text is turned to, 1 to [TreeEffects.FACINGS].
     */
    fun treeDensity(divisor: Int) {
        echoClient.send("divide=".toByteArray() + divisor.coerceIn(1, TreeEffects.FACINGS).toByte(), ChristmasStrip.currentAddress)
    }

    fun detect() {
        println("Detect called.")
        echoClient.sendBroadCast("Detect")
    }
}