package com.darvader.smarthome.ledstrip.christmas.music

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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.darvader.smarthome.R
import com.darvader.smarthome.ledstrip.christmas.ChristmasTreeActivity

/**
 * Keeps the phone listening for the tree's music effects while the tree screen is closed or the
 * phone is locked: a foreground service that owns the microphone, holds the processor and the
 * Wi-Fi awake, and shows a notification with a Stop action for as long as the microphone is open.
 *
 * Android only lets it start while the app is on screen, which is where the effect is tapped.
 */
class MusicService : Service() {

    companion object {
        private const val TAG = "MusicService"
        private const val CHANNEL_ID = "treemusic"
        private const val NOTIFICATION_ID = 4712
        private const val ACTION_STOP = "com.darvader.smarthome.treemusic.STOP"
        private const val EXTRA_ADDRESS = "address"

        /** Whether the microphone is open for the tree right now. */
        @Volatile
        var listening = false
            private set

        /** Whether the last attempt ended because the microphone could not be used. */
        @Volatile
        var failed = false
            private set

        /** Called on the main thread whenever [listening] changes; the tree screen shows it. */
        var onChange: (() -> Unit)? = null

        /** Starts listening for the tree at [address], or moves a running microphone over to it. */
        fun start(context: Context, address: String) {
            failed = false
            ContextCompat.startForegroundService(
                context, Intent(context, MusicService::class.java).putExtra(EXTRA_ADDRESS, address)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MusicService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var listener: MusicListener? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, getString(R.string.tree_music_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = getString(R.string.tree_music_channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.getStringExtra(EXTRA_ADDRESS)
        if (intent?.action == ACTION_STOP || address.isNullOrEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
        } catch (e: Exception) {
            // E.g. started while the app is not on screen, or without the microphone permission.
            Log.e(TAG, "Could not start in foreground: ${e.message}")
            failed = true
            stopSelf()
            return START_NOT_STICKY
        }

        listener?.stop()
        listener = MusicListener(address) {
            // Called from the listening thread when the microphone cannot be used.
            failed = true
            main.post { stopSelf() }
        }.also { it.start() }
        acquireLocks()
        changed(true)
        // Not restarted by Android: a microphone may only be opened from the screen.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        listener?.stop()
        listener = null
        releaseLocks()
        changed(false)
        super.onDestroy()
    }

    /** Swiping the app away ends the listening too. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun changed(now: Boolean) {
        listening = now
        main.post { onChange?.invoke() }
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SmartHome:TreeMusic").apply {
                setReferenceCounted(false)
                acquire() // held until the service stops: the analysis must not pause with the screen off
            }
        }
        if (wifiLock == null) {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            // Without it the Wi-Fi saves power with the screen off and the tree lags behind the music.
            @Suppress("DEPRECATION")
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SmartHome:TreeMusic").apply {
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

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, ChristmasTreeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MusicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.tree_music_notification_title))
            .setContentText(getString(R.string.tree_music_notification_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.tree_music_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}
