package com.darvader.smarthome.matrix.livescore

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Keeps one WebSocket connection to the SAMS ticker open for the selected region.
 *
 * Uses OkHttp (correct TLS/SNI handling behind CloudFront, built-in pings) and reconnects with
 * exponential backoff whenever the connection drops, until [disconnect] is called.
 */
class LiveScoreWebSocketManager {

    companion object {
        private const val TAG = "LiveScoreWebSocket"
        const val WEB_SOCKET_URL_DVV = "wss://backend.sams-ticker.de/indoor/dvv"
        const val WEB_SOCKET_URL_TVV = "wss://backend.sams-ticker.de/indoor/tvv"

        private const val INITIAL_RECONNECT_DELAY_MS = 2_000L
        private const val MAX_RECONNECT_DELAY_MS = 60_000L

        private val client: OkHttpClient = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS) // detects dead connections (e.g. network switch)
            .readTimeout(0, TimeUnit.MILLISECONDS) // the socket is idle between match updates
            .build()

        /**
         * The SAMS backend (behind CloudFront) rejects requests with 403 unless they carry an
         * Origin header of the ticker frontend, e.g. https://tvv.sams-ticker.de.
         * Derives that origin from the last path segment of a REST or WebSocket URL ("tvv", "dvv").
         */
        fun samsOriginFor(url: String): String? {
            if (!url.contains("backend.sams-ticker.de")) return null
            val instance = url.trimEnd('/').substringAfterLast('/')
            return "https://$instance.sams-ticker.de"
        }
    }

    interface WebSocketListener {
        fun onMatchUpdate(payload: JSONObject)
        fun onWebSocketConnected()
        fun onWebSocketDisconnected()
        fun onWebSocketError(error: String)
    }

    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var listener: WebSocketListener? = null
    private var webSocket: WebSocket? = null
    private var currentUrl: String? = null
    private var connected = false

    /** Incremented whenever a socket is replaced, so callbacks of old sockets are ignored. */
    private var generation = 0
    private var reconnectDelayMs = INITIAL_RECONNECT_DELAY_MS
    private var reconnectTask: ScheduledFuture<*>? = null

    fun setListener(listener: WebSocketListener) {
        this.listener = listener
    }

    /** Connects to the WebSocket of [region] (a ticker REST URL or TEST_MODE). */
    @Synchronized
    fun connect(region: String) {
        val url = when {
            region.contains("tvv") -> WEB_SOCKET_URL_TVV
            region.contains("dvv") -> WEB_SOCKET_URL_DVV
            else -> null // No WebSocket for TEST_MODE
        }
        if (url == null) {
            disconnect()
            return
        }
        if (url == currentUrl && webSocket != null) return // already connected or connecting

        disconnect()
        currentUrl = url
        reconnectDelayMs = INITIAL_RECONNECT_DELAY_MS
        open()
    }

    /** Drops the current connection (if any) and connects again immediately. */
    @Synchronized
    fun reconnect() {
        if (currentUrl == null) return
        generation++
        reconnectTask?.cancel(false)
        webSocket?.cancel()
        webSocket = null
        connected = false
        reconnectDelayMs = INITIAL_RECONNECT_DELAY_MS
        open()
    }

    /** Closes the connection and stops reconnecting. */
    @Synchronized
    fun disconnect() {
        currentUrl = null
        generation++
        reconnectTask?.cancel(false)
        reconnectTask = null
        webSocket?.close(1000, null)
        webSocket = null
        connected = false
    }

    @Synchronized
    fun isConnected(): Boolean = connected

    @Synchronized
    private fun open() {
        val url = currentUrl ?: return
        val socketGeneration = ++generation
        val requestBuilder = Request.Builder().url(url)
        samsOriginFor(url)?.let { requestBuilder.header("Origin", it) }

        Log.d(TAG, "Connecting to $url")
        webSocket = client.newWebSocket(requestBuilder.build(), object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!markConnected(socketGeneration)) return
                Log.d(TAG, "WebSocket connected")
                listener?.onWebSocketConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isCurrent(socketGeneration)) handleMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket closed by server: $code $reason")
                connectionLost(socketGeneration, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val error = "${t.javaClass.simpleName}: ${t.message} (HTTP ${response?.code})"
                Log.e(TAG, "WebSocket failure: $error")
                connectionLost(socketGeneration, error)
            }
        })
    }

    @Synchronized
    private fun isCurrent(socketGeneration: Int) = socketGeneration == generation

    @Synchronized
    private fun markConnected(socketGeneration: Int): Boolean {
        if (socketGeneration != generation) return false
        connected = true
        reconnectDelayMs = INITIAL_RECONNECT_DELAY_MS
        return true
    }

    private fun connectionLost(socketGeneration: Int, error: String?) {
        synchronized(this) {
            if (socketGeneration != generation) return // replaced or intentionally closed
            webSocket = null
            connected = false
            scheduleReconnect()
        }
        error?.let { listener?.onWebSocketError(it) }
        listener?.onWebSocketDisconnected()
    }

    // Caller holds the lock.
    private fun scheduleReconnect() {
        if (currentUrl == null) return
        val delay = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(MAX_RECONNECT_DELAY_MS)
        val expectedGeneration = generation
        Log.d(TAG, "Reconnecting in ${delay}ms")
        reconnectTask = scheduler.schedule(Runnable {
            synchronized(this) {
                if (expectedGeneration == generation && webSocket == null) open()
            }
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun handleMessage(message: String) {
        try {
            val json = JSONObject(message)
            if (json.optString("type") == "MATCH_UPDATE") {
                Log.d(TAG, "Received MATCH_UPDATE")
                listener?.onMatchUpdate(json.getJSONObject("payload"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing WebSocket message: ${e.message}")
        }
    }
}
