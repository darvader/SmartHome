package com.darvader.smarthome.ledstrip.christmas

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.SmartHomeActivity
import com.darvader.smarthome.databinding.ActivityChristmasTreeBinding
import com.darvader.smarthome.ledstrip.christmas.music.MusicListener
import com.darvader.smarthome.ledstrip.christmas.scan.TreeScanActivity
import com.darvader.smarthome.ledstrip.christmas.scan.TreeStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider

/**
 * The Christmas tree: the tree drawn from its measured lights on top, playing the chosen effect,
 * the effects to pick from below it, and the two sliders that shape the running effect.
 */
class ChristmasTreeActivity : AppCompatActivity() {

    companion object {
        val tree = ChristmasStrip()
        private const val PREFERENCE_EFFECT = "effect"
        private const val COLUMNS = 3
        private const val REQUEST_MICROPHONE = 31
    }

    init {
        SmartHomeActivity.echoServer.register(tree)
    }

    lateinit var binding: ActivityChristmasTreeBinding
    private val tiles = HashMap<String, View>()
    private val controllerButtons = HashMap<String, MaterialButton>()
    private var selected: TreeEffect? = null
    private val buttonTree = TreeShape.cone(44)

    /** The microphone, while a music effect runs and this screen is in front. */
    private var listener: MusicListener? = null
    /** Whether a music effect was started here; listening pauses and resumes with the screen. */
    private var musicWanted = false
    /** Why the phone is not listening although a music effect is chosen, or 0. */
    private var musicProblem = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChristmasTreeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        tree.christmasTreeActivity = this
        tree.restoreAddress()

        binding.treePreview.turnable = true
        binding.treePreview.dotDp = 1.5f
        binding.treeOff.setOnClickListener {
            tree.off()
            stopListening()
            binding.treePreview.playing = false
            binding.treePreview.effect = null
            mark(null)
        }
        binding.scanTree.setOnClickListener { startActivity(Intent(this, TreeScanActivity::class.java)) }

        addEffects(getString(R.string.tree_section_festive), TreeEffects.festive)
        addEffects(getString(R.string.tree_section_music), TreeEffects.music)
        addEffects(getString(R.string.tree_section_shapes), TreeEffects.shapes)
        addEffects(getString(R.string.tree_section_rainbows), TreeEffects.rainbows)

        binding.speed.addOnChangeListener { _, value, _ -> binding.treePreview.pace = paceOf(value) }
        binding.speed.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            // Sent when the finger lifts: the controller stores every value it gets.
            override fun onStopTrackingTouch(slider: Slider) = tree.treeSpeed(waitTimeOf(slider.value))
        })
        binding.amount.addOnChangeListener { _, value, _ -> binding.treePreview.amount = value.toInt() }
        binding.amount.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) = tree.treeDensity(slider.value.toInt())
        })

        // The effect picked last time is shown again; it is only sent when the user taps one.
        val last = TreeEffects.byCommand(preferences().getString(PREFERENCE_EFFECT, null)) ?: TreeEffects.shapes[1]
        show(last)

        for (address in tree.addresses) addController(address)
        showControllerStatus()
        tree.detect()
    }

    override fun onResume() {
        super.onResume()
        // The map of the last scan, or a stand-in until the tree has been scanned.
        val model = TreeStore.load(this)
        if (model != null) {
            binding.treePreview.shape = TreeShape.fromModel(model)
            binding.scanSummary.text = getString(R.string.tree_scanned, model.measuredCount, model.count)
            binding.scanTree.setText(R.string.tree_scan_again)
        } else {
            binding.treePreview.shape = TreeShape.cone(220)
            binding.scanSummary.setText(R.string.tree_not_scanned)
            binding.scanTree.setText(R.string.tree_scan)
        }
        binding.treePreview.playing = binding.treePreview.effect != null
        if (musicWanted && selected?.music == true) startListening(askForPermission = false)
    }

    override fun onPause() {
        super.onPause()
        binding.treePreview.playing = false
        // The microphone is only open while this screen is in front.
        stopListening(forget = false)
    }

    private fun preferences() = getSharedPreferences(ChristmasStrip.PREFERENCES, MODE_PRIVATE)

    /** The controller counts a wait time per step, 1 (fast) to 100 (slow); the slider is its reverse. */
    private fun waitTimeOf(slider: Float): Int = 100 - slider.toInt()

    /** Same formula as the controller: an effect runs at its normal pace with a wait time of 20. */
    private fun paceOf(slider: Float): Float = 25f / (waitTimeOf(slider) + 5f)

    // ---------- effects ----------

    private fun addEffects(title: String, effects: List<TreeEffect>) {
        binding.effectList.addView(
            TextView(this).apply {
                text = title
                typeface = Typeface.SERIF
                textSize = 18f
                setTextColor(ContextCompat.getColor(context, R.color.tree_snow))
                setPadding(dp(4), dp(18), 0, dp(8))
            }
        )
        for (row in effects.chunked(COLUMNS)) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (effect in row) {
                line.addView(tile(effect), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            // An incomplete last row keeps the column width.
            repeat(COLUMNS - row.size) {
                line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
            }
            binding.effectList.addView(line)
        }
    }

    /** A button for one effect: the effect on a small tree, and its name. */
    private fun tile(effect: TreeEffect): View {
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            contentDescription = effect.name
            setPadding(dp(6), dp(6), dp(6), dp(4))
            setOnClickListener { start(effect) }
        }
        view.addView(
            TreeDotsView(this).apply {
                shape = buttonTree
                this.effect = effect
                amount = if (effect.startAmount > 0) effect.startAmount else 1
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)),
        )
        view.addView(
            TextView(this).apply {
                text = effect.name
                textSize = 13f
                gravity = Gravity.CENTER
                minLines = 2
                maxLines = 2
                setTextColor(ContextCompat.getColor(context, R.color.tree_snow))
            }
        )
        tiles[effect.command] = view
        frame(view, false)
        return view
    }

    private fun frame(view: View, chosen: Boolean) {
        view.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(ContextCompat.getColor(this@ChristmasTreeActivity, R.color.tree_needle))
            setStroke(dp(if (chosen) 2 else 1), ContextCompat.getColor(this@ChristmasTreeActivity, if (chosen) R.color.tree_candle else R.color.tree_moss))
        }
        view.isSelected = chosen
    }

    private fun mark(effect: TreeEffect?) {
        selected = effect
        for ((command, view) in tiles) frame(view, command == effect?.command)
    }

    /** Starts [effect] on the tree and shows it. */
    private fun start(effect: TreeEffect) {
        if (ChristmasStrip.currentAddress.isEmpty()) {
            binding.controllerStatus.setText(R.string.tree_pick_controller)
            return
        }
        tree.treeEffect(effect.command)
        preferences().edit().putString(PREFERENCE_EFFECT, effect.command).apply()
        if (effect.music) startListening(askForPermission = true) else stopListening()
        // The controller starts these effects with their own amount and the normal pace.
        if (effect.startAmount > 0) {
            binding.amount.value = effect.startAmount.toFloat().coerceIn(binding.amount.valueFrom, binding.amount.valueTo)
            binding.speed.value = 80f
        }
        show(effect)
    }

    /** Shows [effect] on the big tree and sets the sliders up for it, without sending anything. */
    private fun show(effect: TreeEffect) {
        mark(effect)
        binding.treePreview.amount = binding.amount.value.toInt()
        binding.treePreview.pace = paceOf(binding.speed.value)
        binding.treePreview.effect = effect
        binding.treePreview.playing = true
        binding.amountLabel.text = effect.amountLabel ?: getString(R.string.tree_amount_unused)
        binding.amount.isEnabled = effect.amountLabel != null
        binding.amountLabel.alpha = if (effect.amountLabel != null) 1f else 0.5f
        showMusicStatus()
    }

    // ---------- music ----------

    /** Opens the microphone and starts telling the tree what it hears. */
    private fun startListening(askForPermission: Boolean) {
        musicWanted = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (askForPermission) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            }
            return
        }
        val address = ChristmasStrip.currentAddress
        if (listener != null || address.isEmpty()) return
        musicProblem = 0
        listener = MusicListener(address) {
            runOnUiThread {
                listener = null
                musicWanted = false
                musicProblem = R.string.tree_music_failed
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                showMusicStatus()
            }
        }.also { it.start() }
        // The tree only follows the music while this screen is on.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showMusicStatus()
    }

    /** Closes the microphone. With [forget] false the screen is only leaving the front for now. */
    private fun stopListening(forget: Boolean = true) {
        if (forget) musicWanted = false
        listener?.stop()
        listener = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showMusicStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_MICROPHONE) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (selected?.music == true) startListening(askForPermission = false)
        } else {
            musicWanted = false
            musicProblem = R.string.tree_music_no_permission
            showMusicStatus()
        }
    }

    /** Says below the tree whether the phone is listening; hidden for effects without music. */
    private fun showMusicStatus() {
        if (selected?.music != true) {
            binding.musicStatus.visibility = View.GONE
            return
        }
        binding.musicStatus.visibility = View.VISIBLE
        binding.musicStatus.setText(
            when {
                listener != null -> R.string.tree_music_listening
                musicProblem != 0 -> musicProblem
                else -> R.string.tree_music_waiting
            }
        )
    }

    // ---------- controllers ----------

    /** Called when a strip controller answers the search; several strips in the house do. */
    fun addController(address: String) {
        if (controllerButtons.containsKey(address)) return
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = address.substringAfterLast('.').let { ".$it" }
            contentDescription = getString(R.string.tree_controller_description, address)
            setOnClickListener {
                ChristmasStrip.currentAddress = address
                // Remember which strip is the tree: several strips answer the search.
                preferences().edit().putString(ChristmasStrip.PREFERENCE_ADDRESS, address).apply()
                showControllerStatus()
                // A running microphone follows to the newly chosen controller.
                if (listener != null) {
                    stopListening(forget = false)
                    startListening(askForPermission = false)
                }
            }
        }
        controllerButtons[address] = button
        binding.controllers.addView(
            button,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) },
        )
        showControllerStatus()
    }

    private fun showControllerStatus() {
        val current = ChristmasStrip.currentAddress
        for ((address, button) in controllerButtons) {
            val chosen = address == current
            button.strokeWidth = dp(if (chosen) 2 else 1)
            button.setStrokeColorResource(if (chosen) R.color.tree_candle else R.color.tree_moss)
            button.setTextColor(ContextCompat.getColor(this, if (chosen) R.color.tree_candle else R.color.tree_snow_dim))
        }
        binding.controllerStatus.text = when {
            current.isEmpty() && controllerButtons.isEmpty() -> getString(R.string.tree_searching)
            current.isEmpty() -> getString(R.string.tree_pick_controller)
            controllerButtons.containsKey(current) -> getString(R.string.tree_controller, current)
            else -> getString(R.string.tree_controller_silent, current)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
