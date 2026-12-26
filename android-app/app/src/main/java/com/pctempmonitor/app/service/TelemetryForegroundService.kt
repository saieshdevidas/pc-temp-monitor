package com.pctempmonitor.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pctempmonitor.app.R
import com.pctempmonitor.app.data.TelemetryRepository
import com.pctempmonitor.app.model.TelemetrySnapshot
import com.pctempmonitor.app.ui.MainActivity

class TelemetryForegroundService : Service() {

    private var lastAlertAtMs = 0L
    private var lastNotifyAtMs = 0L

    override fun onCreate() {
        super.onCreate()
        TelemetryRepository.init(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            TelemetryRepository.disconnect()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_REFRESH) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(LIVE_NOTIFICATION_ID, buildLiveNotification(TelemetryRepository.snapshot.value))
            return START_STICKY
        }

        val initial = buildLiveNotification(TelemetryRepository.snapshot.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                LIVE_NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(LIVE_NOTIFICATION_ID, initial)
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        TelemetryRepository.onSnapshotCallback = { snap ->
            val now = System.currentTimeMillis()
            // Throttle notification redraws to >= 4s to save battery while staying live
            if (now - lastNotifyAtMs >= 4_000L) {
                lastNotifyAtMs = now
                nm.notify(LIVE_NOTIFICATION_ID, buildLiveNotification(snap))
            }
            maybeSendAlert(nm, snap)
        }
        TelemetryRepository.connect()

        return START_STICKY
    }

    override fun onDestroy() {
        TelemetryRepository.onSnapshotCallback = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val liveChannel = NotificationChannel(
            CHANNEL_LIVE,
            "Live PC Telemetry",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent ongoing CPU & GPU temperature readout"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "High Temp & Load Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when CPU/GPU crosses configured thresholds"
        }

        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(alertChannel)
    }

    private fun buildLiveNotification(snap: TelemetrySnapshot?): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TelemetryForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val prefs = TelemetryRepository.notifPrefs.value
        val title = snap?.compactNotificationLine(prefs) ?: "Connecting to PC agent"
        val subText = snap?.compactNotificationSubtext(prefs) ?: "Waiting for stream"
        val bigText = snap?.expandedNotificationText(prefs) ?: subText
        val peakTemp = listOfNotNull(snap?.gpuTemp, snap?.cpuTemp).maxOrNull() ?: 0.0
        val tintColor = when {
            peakTemp >= 80.0 -> 0xFFF43F5E.toInt()
            peakTemp >= 65.0 -> 0xFFF59E0B.toInt()
            else -> 0xFF34D399.toInt()
        }

        return NotificationCompat.Builder(this, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_stat_temp)
            .setColor(tintColor)
            .setContentTitle(title)
            .setContentText(subText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stopIntent)
            .build()
    }

    private fun maybeSendAlert(nm: NotificationManager, snap: TelemetrySnapshot) {
        val cfg = TelemetryRepository.thresholds.value
        if (!cfg.enabled) return
        val now = System.currentTimeMillis()
        if (now - lastAlertAtMs < ALERT_COOLDOWN_MS) return

        val warnings = mutableListOf<String>()
        if (snap.gpuTemp != null && snap.gpuTemp >= cfg.maxGpuTempC) {
            warnings.add("GPU Temp ${snap.gpuTemp.toInt()}°C (≥${cfg.maxGpuTempC}°C)")
        }
        if (snap.cpuTemp != null && snap.cpuTemp >= cfg.maxCpuTempC) {
            warnings.add("CPU Temp ${snap.cpuTemp.toInt()}°C (≥${cfg.maxCpuTempC}°C)")
        }
        if (snap.gpuUsage != null && snap.gpuUsage >= cfg.maxGpuLoadPct) {
            warnings.add("GPU Load ${snap.gpuUsage.toInt()}%")
        }

        if (warnings.isEmpty()) return
        lastAlertAtMs = now

        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_temp)
            .setColor(0xFFEF4444.toInt())
            .setContentTitle("PC Thermal Alert")
            .setContentText(warnings.joinToString(" • "))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(ALERT_NOTIFICATION_ID, notif)
    }

    companion object {
        const val CHANNEL_LIVE = "telemetry_live"
        const val CHANNEL_ALERTS = "telemetry_alerts"
        const val LIVE_NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 1002
        const val ACTION_START = "com.pctempmonitor.app.START"
        const val ACTION_STOP = "com.pctempmonitor.app.STOP"
        const val ACTION_REFRESH = "com.pctempmonitor.app.REFRESH"
        private const val ALERT_COOLDOWN_MS = 120_000L

        fun start(context: Context) {
            val intent = Intent(context, TelemetryForegroundService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun refreshNow(context: Context) {
            if (!TelemetryRepository.monitoringActive.value) return
            val intent = Intent(context, TelemetryForegroundService::class.java).apply {
                action = ACTION_REFRESH
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TelemetryForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
