package com.darvader.smarthome.ledstrip

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.databinding.ActivityFftLedBinding

/** Listens with the phone's microphone and sends the spectrum to the chosen LED strip. */
class FFTLed : AppCompatActivity() {

    private lateinit var binding: ActivityFftLedBinding
    private val audioRecordThread = AudioRecordThread()
    private var listening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFftLedBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.musicNote.text =
            if (LedStrip.currentAddress.isEmpty()) getString(R.string.music_note_no_strip)
            else getString(R.string.music_note, LedStrip.currentAddress)

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_RECORD_AUDIO_PERMISSION)
            return
        }
        listen()
    }

    private fun listen() {
        if (listening) return
        listening = true
        audioRecordThread.stopped = false
        audioRecordThread.drawView = binding.spectrum
        Thread(audioRecordThread).start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_RECORD_AUDIO_PERMISSION) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) listen()
        else binding.musicNote.setText(R.string.music_no_permission)
    }

    override fun onDestroy() {
        super.onDestroy()
        audioRecordThread.stopped = true
    }

    companion object {
        private const val REQUEST_RECORD_AUDIO_PERMISSION = 200
    }
}
