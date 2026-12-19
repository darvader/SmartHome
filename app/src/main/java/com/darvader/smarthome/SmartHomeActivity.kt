package com.darvader.smarthome

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.darvader.smarthome.booster.BoosterActivity
import com.darvader.smarthome.circulation.CirculationPumpActivity
import com.darvader.smarthome.databinding.ActivitySmartHomeBinding
import com.darvader.smarthome.ledstrip.LedStrip
import com.darvader.smarthome.ledstrip.christmas.music.MusicService
import com.darvader.smarthome.ledstrip.LedStripActivity
import com.darvader.smarthome.ledstrip.christmas.ChristmasTreeActivity
import com.darvader.smarthome.ledstrip.christmas.TreeEffects
import com.darvader.smarthome.ledstrip.christmas.TreeShape
import com.darvader.smarthome.ledstrip.christmas.scan.TreeStore
import com.darvader.smarthome.livingroomlight.LightsActivity
import com.darvader.smarthome.matrix.activity.LedMatrixActivity
import com.darvader.smarthome.ui.DotPictures
import com.darvader.smarthome.ui.show
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmartHomeActivity : AppCompatActivity() {

    companion object {
        val echoServer = EchoServer()
        val echoClient = EchoClient()
        init {
            echoServer.start()
        }
    }

    private lateinit var binding: ActivitySmartHomeBinding
    private val handler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)

    /** The matrix card shows the time, as the matrix itself mostly does. */
    private val tick = object : Runnable {
        override fun run() {
            binding.ledMatrixPicture.text = clockFormat.format(Date())
            handler.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivitySmartHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.ledstrips.setOnClickListener { startActivity(Intent(this, LedStripActivity::class.java)) }
        binding.ledMatrix.setOnClickListener { startActivity(Intent(this, LedMatrixActivity::class.java)) }
        binding.livingRoomLamp.setOnClickListener { startActivity(Intent(this, LightsActivity::class.java)) }
        binding.christmasTree.setOnClickListener { startActivity(Intent(this, ChristmasTreeActivity::class.java)) }
        binding.circulationPump.setOnClickListener { startActivity(Intent(this, CirculationPumpActivity::class.java)) }
        binding.booster.setOnClickListener { startActivity(Intent(this, BoosterActivity::class.java)) }
        binding.allOff.setOnClickListener { allOff() }

        binding.christmasTreePicture.effect = TreeEffects.byCommand("treeSpiralRainbow")

        val gold = ContextCompat.getColor(this, R.color.lamp_gold)
        val water = ContextCompat.getColor(this, R.color.water)
        binding.ledstripsPicture.show(DotPictures.strip())
        binding.lampsPicture.show(DotPictures.lamp(gold))
        binding.pumpPicture.show(DotPictures.drop(water, ContextCompat.getColor(this, R.color.paper)))
        binding.boosterPicture.show(DotPictures.steps(ContextCompat.getColor(this, R.color.paper_dim), gold))
    }

    override fun onResume() {
        super.onResume()
        // The tree card shows the tree as it was last scanned.
        val model = TreeStore.load(this)
        // Hundreds of real lights need smaller dots than the stand-in tree.
        binding.christmasTreePicture.dotDp = if (model != null) 0.9f else 2.2f
        binding.christmasTreePicture.shape = if (model != null) TreeShape.fromModel(model) else TreeShape.cone(90)
        binding.christmasTreeNote.text =
            if (model != null) getString(R.string.tree_scanned, model.measuredCount, model.count) else getString(R.string.tree_home_note)
        tick.run()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun allOff() {
        println("All off called.")
        LedStrip.echoClient.sendBroadCast("off")
        // The tree is dark now, so the phone need not listen for it any longer.
        MusicService.stop(this)
    }
}
