package com.aksaxiterz.qrislistener.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.network.UploadWorker

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in SUPPORTED_ACTIONS) return

        val settings = AppPreferences(context).settings()
        if (!settings.enabled) return

        UploadWorker.enqueue(context)
        UploadWorker.scheduleSafetyNet(context)
        runCatching { ListenerForegroundService.start(context) }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
        )
    }
}
