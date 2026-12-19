package com.darvader.smarthome.ledstrip.christmas.music

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Listens with the phone's microphone and tells the tree what it hears, about 40 times a second.
 * Needs the microphone permission; the caller asks for it before [start].
 */
class MusicListener(private val address: String, private val onFailure: () -> Unit) {

    companion object {
        private const val TAG = "MusicListener"
        private const val SAMPLE_RATE = 44_100
        private const val PORT = 4210
    }

    @Volatile
    private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        MusicSignal.start()
        thread = Thread({ listen() }, "tree-music").also { it.start() }
    }

    fun stop() {
        running = false
        MusicSignal.stop()
        // The microphone is closed by the time this returns, so another listener can open it.
        try {
            thread?.join(400)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun open(source: Int): AudioRecord? {
        val smallest = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (smallest <= 0) return null
        return try {
            val recorder = AudioRecord(
                source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(smallest, MusicAnalyser.WINDOW * 4),
            )
            if (recorder.state == AudioRecord.STATE_INITIALIZED) recorder else null.also { recorder.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Microphone source $source cannot be opened: ${e.message}")
            null
        }
    }

    private fun listen() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        // Voice recognition is the source without automatic volume control, which would pump the levels.
        val recorder = open(MediaRecorder.AudioSource.VOICE_RECOGNITION) ?: open(MediaRecorder.AudioSource.MIC)
        if (recorder == null) {
            fail()
            return
        }
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            val target = InetAddress.getByName(address)
            val analyser = MusicAnalyser(SAMPLE_RATE)
            val samples = ShortArray(MusicAnalyser.HOP)
            recorder.startRecording()
            while (running) {
                var got = 0
                while (got < samples.size && running) {
                    val read = recorder.read(samples, got, samples.size - got)
                    if (read <= 0) throw IllegalStateException("The microphone stopped ($read)")
                    got += read
                }
                if (!running) break
                analyser.add(samples)
                MusicSignal.update(analyser)
                val packet = analyser.packet()
                socket.send(DatagramPacket(packet, packet.size, target, PORT))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Listening ended: ${e.message}")
            if (running) fail()
        } finally {
            try {
                recorder.stop()
            } catch (e: Exception) {
                // It was never started.
            }
            recorder.release()
            socket?.close()
        }
    }

    private fun fail() {
        running = false
        MusicSignal.stop()
        onFailure()
    }
}
