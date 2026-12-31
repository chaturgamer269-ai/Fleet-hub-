package com.fleethub.tracker.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fleethub.tracker.FleetHubApplication
import com.fleethub.tracker.MainActivity
import com.fleethub.tracker.R

/**
 * Foreground service that keeps active transporter tabs alive and triggers
 * periodic refreshes (default: every 40 minutes) even after the user exits
 * FleetHub to use other apps or locks the screen.
 *
 * Shows a quiet persistent notification with "Refresh Now" and "Stop" actions
 * so the user always remains in full control.
 */
class KeepAliveService : Service() {

    private var wakeAlarmPendingIntent: PendingIntent? = null

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_ALARM_TICK) return
            runRefreshTick(forceAll = false)
            scheduleNextWakeAlarm()
            updateNotification()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val filter = IntentFilter(ACTION_ALARM_TICK)
        ContextCompat.registerReceiver(
            this,
            alarmReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as FleetHubApplication

        when (intent?.action) {
            ACTION_STOP -> {
                app.repository.updateSettings { it.copy(backgroundRefreshEnabled = false) }
                app.webViewPool.syncRefreshPolicy()
                cancelNextWakeAlarm()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_REFRESH_NOW -> {
                startForegroundWithNotification()
                runRefreshTick(forceAll = true)
                scheduleNextWakeAlarm()
                updateNotification()
                return START_STICKY
            }

            ACTION_UPDATE -> {
                val settings = app.repository.settings.value
                if (!settings.autoRefreshEnabled || !settings.backgroundRefreshEnabled) {
                    cancelNextWakeAlarm()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundWithNotification()
                scheduleNextWakeAlarm()
                updateNotification()
                return START_STICKY
            }

            else -> {
                startForegroundWithNotification()
                scheduleNextWakeAlarm()
                return START_STICKY
            }
        }
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val app = application as FleetHubApplication
        val settings = app.repository.settings.value
        val tabCount = app.webViewPool.liveTabCount()
        val interval = settings.autoRefreshIntervalMinutes

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshNowIntent = Intent(this, KeepAliveService::class.java).apply {
            action = ACTION_REFRESH_NOW
        }
        val refreshPending = PendingIntent.getService(
            this,
            101,
            refreshNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, KeepAliveService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = when (tabCount) {
            0 -> "Ready · auto-refresh every ${interval}m once a tab opens"
            1 -> "Refreshing 1 live tab every ${interval}m"
            else -> "Refreshing $tabCount live tabs every ${interval}m"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("FleetHub Keep-Alive")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, "Refresh Now", refreshPending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    private fun runRefreshTick(forceAll: Boolean) {
        val app = application as FleetHubApplication
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FleetHub:KeepAliveRefresh")
        wakeLock.setReferenceCounted(false)
        try {
            // Brief wake lock so WebView reloads start reliably before Doze suspends CPU again
            wakeLock.acquire(15_000L)
            if (forceAll) {
                app.webViewPool.refreshAllEligibleNow()
            } else {
                app.webViewPool.refreshDueTabs()
            }
            app.webViewPool.flushAllCookies(app.repository.accounts.value)
        } finally {
            if (wakeLock.isHeld) {
                runCatching { wakeLock.release() }
            }
        }
    }

    private fun scheduleNextWakeAlarm() {
        val app = application as FleetHubApplication
        val settings = app.repository.settings.value
        if (!settings.autoRefreshEnabled || !settings.backgroundRefreshEnabled) {
            cancelNextWakeAlarm()
            return
        }
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = wakeAlarmPendingIntent ?: PendingIntent.getBroadcast(
            this,
            103,
            Intent(ACTION_ALARM_TICK).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ).also { wakeAlarmPendingIntent = it }

        // Check every 10 minutes (or the configured interval, whichever is smaller)
        // so tabs stay close to their target refresh cadence even during Doze.
        val checkMinutes = settings.autoRefreshIntervalMinutes.coerceIn(5, 15)
        val triggerAt = SystemClock.elapsedRealtime() + (checkMinutes * 60_000L)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            triggerAt,
            pi
        )
    }

    private fun cancelNextWakeAlarm() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        wakeAlarmPendingIntent?.let {
            alarmManager.cancel(it)
            wakeAlarmPendingIntent = null
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Background Tab Keep-Alive",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps active transporter tracking tabs refreshed in the background."
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        cancelNextWakeAlarm()
        runCatching { unregisterReceiver(alarmReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "fleethub_keep_alive"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_UPDATE = "com.fleethub.tracker.action.KEEP_ALIVE_UPDATE"
        private const val ACTION_REFRESH_NOW = "com.fleethub.tracker.action.KEEP_ALIVE_REFRESH_NOW"
        private const val ACTION_STOP = "com.fleethub.tracker.action.KEEP_ALIVE_STOP"
        private const val ACTION_ALARM_TICK = "com.fleethub.tracker.action.KEEP_ALIVE_ALARM_TICK"

        fun sync(context: Context, shouldRun: Boolean) {
            if (shouldRun) {
                runCatching {
                    val intent = Intent(context, KeepAliveService::class.java).apply {
                        action = ACTION_UPDATE
                    }
                    ContextCompat.startForegroundService(context, intent)
                }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, KeepAliveService::class.java))
            }
        }
    }
}
