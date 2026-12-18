package com.darvader.smarthome.matrix.activity

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.AdapterView.OnItemSelectedListener
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import com.darvader.smarthome.R
import com.darvader.smarthome.databinding.ActivityLiveScoreBinding
import com.darvader.smarthome.matrix.livescore.League
import com.darvader.smarthome.matrix.livescore.LiveScoreService
import com.darvader.smarthome.matrix.livescore.LiveScoreSession
import com.darvader.smarthome.matrix.livescore.Match

/**
 * Selects region, league and match. The live data itself lives in [LiveScoreSession] and keeps
 * running in [LiveScoreService] after this screen is closed.
 */
class LiveScoreActivity : AppCompatActivity(), LiveScoreSession.Listener {

    companion object {
        const val URL_DVV = "https://backend.sams-ticker.de/live/indoor/tickers/dvv"
        const val URL_TVV = "https://backend.sams-ticker.de/live/indoor/tickers/tvv"
        const val TEST_MODE = "TEST_MODE"
        const val TAG = "LiveScoreActivity"

        private const val PREFS = "LiveScoreActivityPrefs"
        private const val KEY_ASKED_BATTERY = "askedBatteryOptimization"
    }

    private lateinit var binding: ActivityLiveScoreBinding
    private val regions = arrayOf(URL_TVV, URL_DVV, TEST_MODE)
    private val regionNames by lazy { arrayOf("TVV", "DVV", getString(R.string.live_test_mode)) }
    private var leagues: List<League> = emptyList()
    private var selectedLeague: League? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLiveScoreBinding.inflate(layoutInflater)
        setContentView(binding.root)

        LiveScoreSession.init(this)
        LiveScoreSession.addListener(this)
        setupUI()
        requestNotificationPermission()
        requestBatteryOptimizationExemption()
    }

    override fun onDestroy() {
        LiveScoreSession.removeListener(this)
        super.onDestroy()
    }

    private fun setupUI() {
        val adapter = ArrayAdapter(this, R.layout.spinner_item_dark, regionNames)
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item_dark)
        binding.region.adapter = adapter
        val storedRegion = regions.indexOf(LiveScoreSession.region)
        if (storedRegion >= 0) binding.region.setSelection(storedRegion, false)

        binding.region.onItemSelectedListener = object : OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                LiveScoreSession.selectRegion(regions[position])
                LiveScoreService.start(this@LiveScoreActivity)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.leagues.onItemSelectedListener = object : OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val league = leagues.getOrNull(position) ?: return
                selectedLeague = league
                updateMatchesSpinner(league)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.matches.onItemSelectedListener = object : OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val match = selectedLeague?.matches?.getOrNull(position) ?: return
                LiveScoreSession.selectMatch(match.id)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.startScoreboard.setOnClickListener {
            startActivity(Intent(this, ScoreboardActivity::class.java))
        }

        // Restoring the stored association above does not call the listener, so load its leagues here.
        if (storedRegion >= 0) {
            LiveScoreSession.selectRegion(regions[storedRegion])
            LiveScoreService.start(this)
        }
    }

    private fun updateLeaguesSpinner() {
        val adapter = ArrayAdapter(this, R.layout.spinner_item_dark, leagues.map { it.name })
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item_dark)
        binding.leagues.adapter = adapter
        // Keep the league of the followed match selected
        val selectedId = LiveScoreSession.selectedMatchId
        val index = leagues.indexOfFirst { league -> league.matches.any { it.id == selectedId } }
        if (index >= 0) binding.leagues.setSelection(index, false)
        leagues.getOrNull(maxOf(index, 0))?.let {
            selectedLeague = it
            updateMatchesSpinner(it)
        }
    }

    private fun updateMatchesSpinner(league: League) {
        val adapter = ArrayAdapter(this, R.layout.spinner_item_dark,
            league.matches.map { "${it.teamDescription1} – ${it.teamDescription2}" })
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item_dark)
        binding.matches.adapter = adapter
        val index = league.matches.indexOfFirst { it.id == LiveScoreSession.selectedMatchId }
        if (index >= 0) binding.matches.setSelection(index, false)
    }

    /** The followed match: who plays, and one line per set. */
    private fun showSets(match: Match?) {
        if (match == null) {
            binding.teams.visibility = View.GONE
            binding.result.setText(R.string.live_empty)
            return
        }
        binding.teams.visibility = View.VISIBLE
        binding.teams.text = "${match.teamDescription1}\n${match.teamDescription2}"
        binding.result.text =
            if (match.matchSets.isEmpty()) getString(R.string.live_no_sets)
            else match.matchSets.joinToString("\n") { "${getString(R.string.live_set, it.setNumber)}    ${it.team1} : ${it.team2}" }
    }

    // ---- LiveScoreSession.Listener (called on a background thread) ----------------------------

    override fun onLeaguesChanged(leagues: List<League>) {
        runOnUiThread {
            this.leagues = leagues
            updateLeaguesSpinner()
        }
    }

    override fun onMatchChanged(match: Match?) {
        runOnUiThread { showSets(match) }
    }

    override fun onConnectionChanged(connected: Boolean) {
        Log.d(TAG, "WebSocket connected: $connected")
        runOnUiThread { binding.connection.setText(if (connected) R.string.live_connected else R.string.live_disconnected) }
    }

    // ---- permissions for running in the background --------------------------------------------

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    /** Without the exemption, Doze and MIUI may stop the live score in the background. Asked once. */
    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) return
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED_BATTERY, false)) return
        prefs.edit().putBoolean(KEY_ASKED_BATTERY, true).apply()
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            Log.e(TAG, "Cannot request battery optimization exemption: ${e.message}")
        }
    }
}
