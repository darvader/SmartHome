package com.darvader.smarthome.matrix.livescore

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.darvader.smarthome.matrix.activity.LiveScoreActivity

/**
 * Foreground service that keeps the live score running while the app is in the background or the
 * screen is off: it keeps the process alive, holds a CPU wake lock and a Wi-Fi lock, and shows
 * the current score in a notification with a Stop action.
 */
class LiveScoreService : Service(), LiveScoreSession.Listener {

    companion object {
        private const val TAG = "LiveScoreService"
        private const val CHANNEL_ID = "livescore"
        private const val NOTIFICATION_ID = 4711
        private const val ACTION_STOP = "com.darvader.smarthome.livescore.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LiveScoreService::class.java))
        }

        fun stop(context: Context) {
            LiveScoreSession.stop()
            context.stopService(Intent(context, LiveScoreService::class.java))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var connected = false

    override fun onCreate() {
        super.onCreate()
        LiveScoreSession.init(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            LiveScoreSession.stop()
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
        } catch (e: Exception) {
            // E.g. ForegroundServiceStartNotAllowedException when restarted from the background
            // without a battery optimization exemption.
            Log.e(TAG, "Could not start in foreground: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!LiveScoreSession.start()) {
            Log.d(TAG, "No region selected, nothing to run")
            stopSelf()
            return START_NOT_STICKY
        }
        LiveScoreSession.addListener(this)
        connected = LiveScoreSession.isConnected()
        acquireLocks()
        updateNotification()
        // Android recreates the service (and the session from its stored state) if it is killed.
        return START_STICKY
    }

    override fun onDestroy() {
        LiveScoreSession.removeListener(this)
        releaseLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---- LiveScoreSession.Listener ------------------------------------------------------------

    override fun onMatchChanged(match: Match?) = updateNotification()

    override fun onConnectionChanged(connected: Boolean) {
        this.connected = connected
        updateNotification()
    }

    // ---- locks --------------------------------------------------------------------------------

    private fun acquireLocks() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartHome:LiveScore").apply {
                setReferenceCounted(false)
                acquire() // held until the service stops; live score must not pause with the screen off
            }
        }
        if (wifiLock == null) {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SmartHome:LiveScore").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    // ---- notification -------------------------------------------------------------------------

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "Live score", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Keeps the live score and the LED matrix scoreboard running"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val match = LiveScoreSession.currentMatch()
        val title = match?.let { "${it.teamDescription1} : ${it.teamDescription2}" } ?: "Live score running"
        val score = match?.let { m ->
            val sets = "Sets ${m.setPointsTeam1}:${m.setPointsTeam2}"
            val current = m.matchSets.lastOrNull()?.let { " · ${it.team1}:${it.team2}" } ?: ""
            sets + current
        } ?: "No match selected"
        val text = if (connected) score else "$score · reconnecting…"

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, LiveScoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, LiveScoreService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }
}
