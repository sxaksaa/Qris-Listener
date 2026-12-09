package com.aksaxiterz.qrislistener.test

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.aksaxiterz.qrislistener.BuildConfig
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.ListenerSettings
import com.aksaxiterz.qrislistener.listener.ListenerConnection
import com.aksaxiterz.qrislistener.network.UploadWorker
import com.aksaxiterz.qrislistener.service.ListenerForegroundService
import org.json.JSONArray
import org.json.JSONObject

/** Local test controls exist only in the isolated, loopback-only staging source set. */
class StagingControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        check(BuildConfig.STAGING_LOOPBACK_ONLY && context.packageName.endsWith(".optimized.staging"))
        val preferences = AppPreferences(context)
        when (intent.getStringExtra("command")) {
            "setup" -> {
                preferences.save(ListenerSettings(
                    webhookToken = "staging-smoke-token",
                    webhookSecret = "staging-smoke-secret",
                    allowedPackage = "com.android.shell",
                    deviceId = "staging-smoke-device",
                    enabled = true,
                ))
                UploadWorker.enqueue(context)
                UploadWorker.scheduleSafetyNet(context)
                ListenerForegroundService.start(context)
            }
            "bad-token" -> preferences.save(preferences.settings().copy(webhookToken = "bad-staging-token"))
            "resume" -> {
                preferences.save(preferences.settings().copy(webhookToken = "staging-smoke-token"))
                preferences.retryConfigurationFailures()
                UploadWorker.enqueue(context)
            }
            "remove-task" -> context.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
            "restart-process" -> Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 500)
            "stop" -> {
                preferences.save(preferences.settings().copy(enabled = false))
                UploadWorker.cancelScheduledWork(context)
                ListenerForegroundService.stop(context)
            }
        }
        val foreground = context.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.id == 1203 }?.notification
        resultData = JSONObject().apply {
            put("enabled", preferences.settings().enabled)
            put("connected", ListenerConnection.connected.value)
            put("queued", preferences.queue().size)
            put("failed", preferences.failedQueue().size)
            put("blocked", preferences.configurationBlockedCode())
            put("last_code", preferences.uploadStatus()?.responseCode)
            put("accepted_at", preferences.uploadStatus()?.acceptedAt ?: 0)
            put("attempts", JSONArray(preferences.queue().map { it.attempts }))
            put("notification_title", foreground?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
            put("notification_text", foreground?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        }.toString()
    }
}
