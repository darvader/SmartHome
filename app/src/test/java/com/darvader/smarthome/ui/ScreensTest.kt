package com.darvader.smarthome.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.booster.Booster
import com.darvader.smarthome.booster.BoosterActivity
import com.darvader.smarthome.circulation.CirculationPump
import com.darvader.smarthome.circulation.CirculationPumpActivity
import com.darvader.smarthome.matrix.activity.AnimationsActivity
import com.darvader.smarthome.matrix.activity.VideoActivity
import com.darvader.smarthome.ledstrip.DrawView
import com.darvader.smarthome.ledstrip.FFTLed
import com.darvader.smarthome.ledstrip.LedStripActivity
import com.darvader.smarthome.ledstrip.christmas.TreeDotsView
import com.darvader.smarthome.ledstrip.christmas.TreeEffect
import com.darvader.smarthome.ledstrip.christmas.TreeEffects
import com.darvader.smarthome.ledstrip.christmas.TreeShape
import com.darvader.smarthome.livingroomlight.LightsActivity
import com.darvader.smarthome.matrix.LedMatrix
import com.darvader.smarthome.matrix.activity.LedMatrixActivity
import com.darvader.smarthome.matrix.activity.LiveScoreActivity
import com.darvader.smarthome.matrix.activity.ScoreboardActivity
import com.darvader.smarthome.matrix.activity.CounterActivity
import com.darvader.smarthome.matrix.activity.TimeActivity
import com.darvader.smarthome.matrix.activity.TimerActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws every screen to a picture, to look at the layouts without a phone. Runs only when the
 * environment variable SHOTS_DIR names a folder; SHOTS_ONLY limits it to one screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1500dp-440dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {

    private fun <T : Activity> shot(name: String, type: Class<T>, prepare: (T) -> Unit = {}) {
        val dir = System.getenv("SHOTS_DIR") ?: return
        val only = System.getenv("SHOTS_ONLY")
        if (!only.isNullOrEmpty() && only != name) return
        // Nothing these screens send may reach a real device: addresses reserved for documentation.
        CirculationPump.circulationAddress = "192.0.2.45"
        Booster.booster1Address = "192.0.2.94"
        Booster.booster2Address = "192.0.2.11"
        LedMatrix.matrixAddress = "192.0.2.62"
        val activity = Robolectric.buildActivity(type).setup().get()
        prepare(activity)
        shadowOf(Looper.getMainLooper()).idle()
        val root: View = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.width, root.height)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The lettering on the big preview and on its buttons. TREE_MAP names a scanned map, if there is one. */
    @Test
    fun lettering() {
        val dir = System.getenv("SHOTS_DIR") ?: return
        val map = System.getenv("TREE_MAP")?.let { com.darvader.smarthome.ledstrip.christmas.scan.core.TreeModel.fromBlob(File(it).readBytes()) }
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val bitmap = Bitmap.createBitmap(1500, 1300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(12, 26, 20))
        fun draw(command: String, shape: TreeShape, amount: Int, still: Float?, size: Int, x: Int, y: Int, dot: Float) {
            val known = TreeEffects.byCommand(command)!!
            val view = TreeDotsView(context)
            view.shape = shape
            view.dotDp = dot
            view.amount = amount
            view.effect = if (still == null) known else TreeEffect(command, "", null, 1, still, known::paint)
            view.layout(0, 0, size, size)
            canvas.save()
            canvas.translate(x.toFloat(), y.toFloat())
            view.draw(canvas)
            canvas.restore()
        }
        val tree = map?.let { TreeShape.fromModel(it) } ?: TreeShape.cone(550)
        listOf(1.2f, 3.2f, 4.35f).forEachIndexed { k, t -> draw("treeLetters", tree, 1, t, 480, k * 500, 0, 1.5f) }
        listOf(3.55f, 5.3f).forEachIndexed { k, t -> draw("treeTicker", tree, 7, t, 480, k * 500, 500, 1.5f) }
        draw("treeLetters", tree, 13, 14f, 480, 1000, 500, 1.5f)
        draw("treeLetters", TreeShape.cone(320), 1, null, 176, 100, 1050, 1.1f)
        draw("treeTicker", TreeShape.cone(320), 1, null, 176, 400, 1050, 1.1f)
        FileOutputStream(File(dir, "lettering.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun home() = shot("home", SmartHomeActivity::class.java)

    @Test
    fun matrix() = shot("matrix", LedMatrixActivity::class.java) {
        LedMatrixActivity.ledMatrix.addresses.addAll(listOf("192.0.2.61", "192.0.2.62"))
        LedMatrix.matrixAddress = "192.0.2.62"
        it.showMatrices()
    }

    @Test
    fun scoreboard() = shot("scoreboard", ScoreboardActivity::class.java) {
        it.ledMatrix.pointsLeft = 12
        it.ledMatrix.pointsRight = 8
        it.ledMatrix.setsLeft = 1
        it.ledMatrix.updateScore()
        it.binding.timeoutText.visibility = View.VISIBLE
        it.binding.timeoutText.text = it.getString(com.darvader.smarthome.R.string.score_timeout_left, 21)
        it.binding.timeoutBar.visibility = View.VISIBLE
        it.binding.timeoutBar.progress = 30
    }

    @Test
    fun liveScore() = shot("livescore", LiveScoreActivity::class.java)

    @Test
    fun strip() = shot("strip", LedStripActivity::class.java) {
        it.ledStrip.addresses.addAll(listOf("192.0.2.54", "192.0.2.57"))
        it.showStrips()
        it.binding.redSeekBar.value = 200f
        it.binding.greenSeekBar.value = 90f
        it.binding.rainbow.performClick()
    }

    @Test
    fun music() = shot("music", FFTLed::class.java) {
        it.findViewById<DrawView>(com.darvader.smarthome.R.id.spectrum)
            .setBuffer(FloatArray(512) { i -> 255f * kotlin.math.exp(-i / 60f) * (0.6f + 0.4f * kotlin.math.sin(i * 0.4f)) })
    }

    @Test
    fun lamps() = shot("lamps", LightsActivity::class.java) {
        it.findViewById<com.google.android.material.slider.Slider>(com.darvader.smarthome.R.id.numLamps).value = 4f
        it.findViewById<View>(com.darvader.smarthome.R.id.kitchenLightSwitch).performClick()
    }

    @Test
    fun pump() = shot("pump", CirculationPumpActivity::class.java) { it.showRunning(true) }

    @Test
    fun booster() = shot("booster", BoosterActivity::class.java) { it.showStatus(1, 21.4f, 48f, 153f) }

    @Test
    fun video() = shot("video", VideoActivity::class.java)

    @Test
    fun animation() = shot("animation", AnimationsActivity::class.java)

    @Test
    fun clock() = shot("clock", TimeActivity::class.java) { it.binding.plasma.performClick() }

    @Test
    fun counter() = shot("counter", CounterActivity::class.java) {
        it.ledMatrix.counter = 128
        it.showCounter()
    }

    @Test
    fun timer() = shot("timer", TimerActivity::class.java)
}
