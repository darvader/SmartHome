package com.darvader.smarthome.matrix.livescore

import android.content.Context
import android.content.Intent
import android.util.Log
import com.darvader.smarthome.matrix.LedMatrix
import com.darvader.smarthome.matrix.activity.LedMatrixActivity
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Process-wide live score state: selected region and match, ticker data, WebSocket and the
 * loop that keeps the LED matrix scoreboard up to date.
 *
 * It does not depend on any activity being alive. [LiveScoreService] keeps the process running
 * in the background; the activities only display and change this state.
 * All state changes run on a single worker thread.
 */
object LiveScoreSession :
    MatchDataService.MatchDataListener,
    MatchManager.MatchManagerListener,
    LiveScoreWebSocketManager.WebSocketListener {

    interface Listener {
        fun onLeaguesChanged(leagues: List<League>) {}
        fun onMatchChanged(match: Match?) {}
        fun onConnectionChanged(connected: Boolean) {}
    }

    private const val TAG = "LiveScoreSession"
    private const val PREFS = "LiveScorePrefs"
    private const val KEY_REGION = "region"
    private const val KEY_MATCH_ID = "matchId"
    private const val KEY_DRIVE_MATRIX = "driveMatrix"
    private const val KEY_MATRIX_ADDRESS = "matrixAddress"
    private const val KEY_BROADCAST = "broadcast"

    private const val HEARTBEAT_MS = 1_000L
    private const val REFRESH_MINUTES = 10L
    private const val RETRY_LOAD_SECONDS = 30L
    private const val MIN_RELOAD_INTERVAL_MS = 30_000L

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "LiveScoreSession") }
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val matchManager = MatchManager()
    private val webSocketManager = LiveScoreWebSocketManager()
    private lateinit var appContext: Context
    private lateinit var dataService: MatchDataService

    @Volatile var region: String? = null
        private set
    @Volatile var selectedMatchId: String? = null
        private set
    /** True while the session sends the selected match to the LED matrix scoreboard. */
    @Volatile var isDrivingMatrix = false
        private set
    @Volatile var isRunning = false
        private set
    @Volatile var leagues: List<League> = emptyList()
        private set

    private var heartbeatTask: ScheduledFuture<*>? = null
    private var refreshTask: ScheduledFuture<*>? = null
    private var retryTask: ScheduledFuture<*>? = null
    private var lastLoadStartedAt = 0L
    private var lastScrollText: String? = null

    private val ledMatrix: LedMatrix get() = LedMatrixActivity.ledMatrix

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        dataService = MatchDataService(appContext)
        matchManager.setListener(this)
        webSocketManager.setListener(this)

        val prefs = prefs()
        region = prefs.getString(KEY_REGION, null)
        selectedMatchId = prefs.getString(KEY_MATCH_ID, null)
        isDrivingMatrix = prefs.getBoolean(KEY_DRIVE_MATRIX, false)
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun currentMatch(): Match? = selectedMatchId?.let { matchManager.getMatchById(it) }

    fun isConnected(): Boolean = webSocketManager.isConnected()

    /**
     * Starts or resumes the session from the stored state (also after Android restarted the app).
     * Returns false if there is nothing to run because no region was ever selected.
     */
    fun start(): Boolean {
        val currentRegion = region ?: return false
        worker.execute {
            if (isRunning) return@execute
            isRunning = true
            Log.d(TAG, "Session started for $currentRegion")
            restoreMatrixAddress()
            if (isDrivingMatrix) ledMatrix.startScoreboard()
            webSocketManager.connect(currentRegion)
            loadMatches(force = true)
            heartbeatTask = worker.scheduleWithFixedDelay(Runnable { heartbeat() }, HEARTBEAT_MS, HEARTBEAT_MS, TimeUnit.MILLISECONDS)
            refreshTask = worker.scheduleWithFixedDelay(Runnable { loadMatches(force = true) },
                REFRESH_MINUTES, REFRESH_MINUTES, TimeUnit.MINUTES)
        }
        return true
    }

    /** Stops everything: WebSocket, timers and driving the LED matrix. */
    fun stop() {
        worker.execute {
            isRunning = false
            isDrivingMatrix = false
            prefs().edit().putBoolean(KEY_DRIVE_MATRIX, false).apply()
            heartbeatTask?.cancel(false)
            refreshTask?.cancel(false)
            retryTask?.cancel(false)
            webSocketManager.disconnect()
            Log.d(TAG, "Session stopped")
            listeners.forEach { it.onConnectionChanged(false) }
        }
    }

    /**
     * Ends the live score completely because another theme (clock, animation, timer, …) was
     * started on the matrix: stops the automatic score updates, the WebSocket and the
     * foreground service. Safe to call from any thread and when nothing is running.
     */
    fun finish() {
        if (!::appContext.isInitialized) return
        if (!isRunning && !isDrivingMatrix) return
        // Set synchronously so a heartbeat already queued on the worker no longer sends the score.
        isDrivingMatrix = false
        stop()
        appContext.stopService(Intent(appContext, LiveScoreService::class.java))
    }

    /** Must be called before [start] for a new region; the region is stored synchronously. */
    @Synchronized
    fun selectRegion(newRegion: String) {
        val changed = newRegion != region
        if (changed) {
            region = newRegion
            selectedMatchId = null
            prefs().edit().putString(KEY_REGION, newRegion).remove(KEY_MATCH_ID).apply()
        }
        worker.execute {
            if (!changed && leagues.isNotEmpty()) {
                // Same region (e.g. screen reopened): just republish the data.
                listeners.forEach { it.onLeaguesChanged(leagues) }
                listeners.forEach { it.onMatchChanged(currentMatch()) }
                return@execute
            }
            lastScrollText = null
            leagues = emptyList()
            if (isRunning) webSocketManager.connect(newRegion)
            loadMatches(force = true)
        }
    }

    fun selectMatch(matchId: String) {
        worker.execute {
            if (matchId == selectedMatchId) return@execute
            selectedMatchId = matchId
            lastScrollText = null
            prefs().edit().putString(KEY_MATCH_ID, matchId).apply()
            matchChanged()
        }
    }

    /** Called when the scoreboard is opened: from now on the selected match is sent to the matrix. */
    fun startDrivingMatrix() {
        worker.execute {
            if (selectedMatchId == null) return@execute
            isDrivingMatrix = true
            lastScrollText = null
            saveMatrixAddress()
            prefs().edit().putBoolean(KEY_DRIVE_MATRIX, true).apply()
            matchChanged()
        }
    }

    /** Re-sends the current match to the matrix, e.g. after invert was toggled. */
    fun refreshMatrix() {
        worker.execute {
            lastScrollText = null
            pushScoreToMatrix()
        }
    }

    fun reconnect() {
        worker.execute {
            val currentRegion = region ?: return@execute
            webSocketManager.disconnect()
            if (isRunning) webSocketManager.connect(currentRegion)
            loadMatches(force = true)
        }
    }

    // ---- data loading -------------------------------------------------------------------------

    private fun loadMatches(force: Boolean) {
        val currentRegion = region ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastLoadStartedAt < MIN_RELOAD_INTERVAL_MS) return
        lastLoadStartedAt = now
        retryTask?.cancel(false)
        dataService.fetchMatchData(currentRegion, this)
    }

    override fun onMatchDataReceived(matchData: JSONObject) {
        worker.execute { matchManager.parseMatches(matchData) }
    }

    override fun onMatchDataError(error: String) {
        Log.e(TAG, "Match data error: $error")
        worker.execute {
            if (isRunning) {
                retryTask = worker.schedule(Runnable { loadMatches(force = true) }, RETRY_LOAD_SECONDS, TimeUnit.SECONDS)
            }
        }
    }

    // ---- MatchManager callbacks (worker thread) -----------------------------------------------

    override fun onMatchesParsed(leagues: List<League>) {
        this.leagues = leagues
        listeners.forEach { it.onLeaguesChanged(leagues) }
        matchChanged()
    }

    override fun onMatchUpdated(match: Match) {
        if (match.id == selectedMatchId) matchChanged()
    }

    override fun onParsingError(error: String) {
        Log.e(TAG, "Parsing error: $error")
    }

    // ---- WebSocket callbacks (OkHttp threads) -------------------------------------------------

    override fun onMatchUpdate(payload: JSONObject) {
        worker.execute { matchManager.updateMatch(payload) }
    }

    override fun onWebSocketConnected() {
        listeners.forEach { it.onConnectionChanged(true) }
        // Catch up on updates missed while disconnected.
        worker.execute { loadMatches(force = false) }
    }

    override fun onWebSocketDisconnected() {
        listeners.forEach { it.onConnectionChanged(false) }
    }

    override fun onWebSocketError(error: String) {
        Log.e(TAG, "WebSocket error: $error")
    }

    // ---- LED matrix ---------------------------------------------------------------------------

    private fun matchChanged() {
        val match = currentMatch()
        listeners.forEach { it.onMatchChanged(match) }
        pushScoreToMatrix()
    }

    private fun heartbeat() {
        // UDP is lossy: re-send the score every second, like the scoreboard screen does.
        if (isDrivingMatrix && currentMatch() != null) ledMatrix.updateScore()
    }

    /** Transfers the selected match to the LED matrix (logic formerly in ScoreboardActivity.inform). */
    private fun pushScoreToMatrix() {
        if (!isDrivingMatrix || !isRunning) return
        val match = currentMatch() ?: return
        val ledMatrix = ledMatrix
        val size = match.matchSets.size

        if (size > 0) {
            val lastSet = match.matchSets[size - 1]
            // switch on a new set
            if ((ledMatrix.pointsLeft > 0 || ledMatrix.pointsRight > 0) && (lastSet.team1 == 0 && lastSet.team2 == 0))
                ledMatrix.switch = !ledMatrix.switch
            // switch on tie-break at 8 points in set 5
            if ((lastSet.team1 == 8 || lastSet.team2 == 8) && size == 5 && (ledMatrix.pointsLeft < 8 && ledMatrix.pointsRight < 8))
                ledMatrix.switch = !ledMatrix.switch

            ledMatrix.pointsLeft = if (ledMatrix.switch) lastSet.team2.toByte() else lastSet.team1.toByte()
            ledMatrix.pointsRight = if (ledMatrix.switch) lastSet.team1.toByte() else lastSet.team2.toByte()

            // When switched, the serving team is shown on the other side
            ledMatrix.leftTeamServes = if (ledMatrix.switch) {
                if (match.leftTeamServes) 0 else 1
            } else {
                if (match.leftTeamServes) 1 else 0
            }
        }
        ledMatrix.setsLeft = if (ledMatrix.switch) match.setPointsTeam2.toByte() else match.setPointsTeam1.toByte()
        ledMatrix.setsRight = if (ledMatrix.switch) match.setPointsTeam1.toByte() else match.setPointsTeam2.toByte()

        val text = scrollText(match)
        if (text != lastScrollText) {
            lastScrollText = text
            ledMatrix.setScrollText(text)
        }
        ledMatrix.updateScore()
    }

    fun scrollText(match: Match): String =
        if (!ledMatrix.invert xor ledMatrix.switch) "${match.teamDescription1}:${match.teamDescription2}"
        else "${match.teamDescription2}:${match.teamDescription1}"

    /** The matrix address is chosen on the LED matrix screen; keep it for a restart in the background. */
    private fun saveMatrixAddress() {
        prefs().edit()
            .putString(KEY_MATRIX_ADDRESS, LedMatrix.matrixAddress)
            .putBoolean(KEY_BROADCAST, LedMatrix.broadcast)
            .apply()
    }

    private fun restoreMatrixAddress() {
        if (LedMatrix.matrixAddress.isNotEmpty()) return
        val prefs = prefs()
        LedMatrix.matrixAddress = prefs.getString(KEY_MATRIX_ADDRESS, "") ?: ""
        LedMatrix.broadcast = prefs.getBoolean(KEY_BROADCAST, false)
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
