package com.aksaxiterz.qrislistener.service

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
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aksaxiterz.qrislistener.MainActivity
import com.aksaxiterz.qrislistener.R
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.listener.ListenerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ListenerForegroundService : Service() {
    private val preferences by lazy { AppPreferences(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var unsubscribe: (() -> Unit)? = null
    private var lastStatus: ListenerStatus? = null
    private val updateNotification = Runnable {
        if (!preferences.settings().enabled) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            val status = currentStatus()
            if (status != lastStatus) {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, serviceNotification(status))
                lastStatus = status
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        promoteToForeground()
        unsubscribe = preferences.observeStatusChanges(::scheduleRefresh)
        scope.launch { ListenerConnection.connected.collect { scheduleRefresh() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !AppPreferences(this).settings().enabled) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        scheduleRefresh()
        return START_STICKY
    }

    override fun onDestroy() {
        unsubscribe?.invoke()
        handler.removeCallbacks(updateNotification)
        scope.cancel()
        super.onDestroy()
    }

    private fun scheduleRefresh() {
        // Coalesce a burst of preference changes; there is no timer or network heartbeat.
        handler.removeCallbacks(updateNotification)
        handler.postDelayed(updateNotification, 150)
    }

    private fun currentStatus(): ListenerStatus {
        val settings = preferences.settings()
        return listenerStatus(
            settings.enabled,
            NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName),
            ListenerConnection.connected.value,
            settings.webhookToken.isNotBlank() && settings.webhookSecret.isNotBlank(),
            preferences.queue().size,
            preferences.failedQueue().size,
            preferences.configurationBlockedCode(),
            preferences.uploadStatus(),
            preferences.retryNotBefore(),
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForeground() {
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        val status = currentStatus()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            serviceNotification(status),
            foregroundType,
        )
        lastStatus = status
    }

    private fun serviceNotification(status: ListenerStatus): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_qris_listener)
            .setContentTitle("QRIS · ${status.title}")
            .setContentText(status.counts)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${status.detail}\n${status.counts}\n${status.lastUpload}"))
            .setSubText(status.lastUpload)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "QRIS listener status",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Menampilkan status listener pembayaran yang sedang aktif."
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "aksa_qris_listener_service"
        private const val NOTIFICATION_ID = 1203
        private const val ACTION_START = "com.aksaxiterz.qrislistener.action.START"
        private const val ACTION_STOP = "com.aksaxiterz.qrislistener.action.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ListenerForegroundService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ListenerForegroundService::class.java))
        }
    }
}
