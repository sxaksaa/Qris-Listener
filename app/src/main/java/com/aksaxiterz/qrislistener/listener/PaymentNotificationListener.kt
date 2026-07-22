package com.aksaxiterz.qrislistener.listener

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.NotificationEvent
import com.aksaxiterz.qrislistener.network.UploadWorker
import com.aksaxiterz.qrislistener.service.ListenerForegroundService
import java.security.MessageDigest

class PaymentNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        processNotification(sbn)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val settings = AppPreferences(this).settings()

        if (settings.enabled) {
            runCatching { ListenerForegroundService.start(this) }
            UploadWorker.enqueue(this)
            UploadWorker.scheduleSafetyNet(this)
        }

        runCatching { activeNotifications.orEmpty().forEach(::processNotification) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationListenerService.requestRebind(
            ComponentName(this, PaymentNotificationListener::class.java),
        )
    }

    private fun processNotification(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = PaymentParser.canonicalText(
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
        )

        if (PaymentNotificationFilter.shouldIgnore(sbn.notification.flags, title, text)) return

        val parsed = PaymentParser.parse(title, text)
        val idMaterial = "${sbn.packageName}|${sbn.key}|${sbn.postTime}|$title|$text"
        val id = MessageDigest.getInstance("SHA-256")
            .digest(idMaterial.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val event = NotificationEvent(
            id = id,
            packageName = sbn.packageName,
            title = title,
            text = text,
            postedAt = sbn.postTime,
            amount = parsed.amount,
            classification = parsed.classification,
        )

        val preferences = AppPreferences(this)
        val settings = preferences.settings()
        if (settings.allowedPackage.isBlank() || sbn.packageName == settings.allowedPackage) {
            preferences.saveLastEvent(event)
        }

        val eligible = settings.enabled &&
            settings.allowedPackage.isNotBlank() &&
            sbn.packageName == settings.allowedPackage &&
            parsed.classification == "success" &&
            parsed.amount != null

        if (eligible) {
            preferences.enqueue(event)
            UploadWorker.enqueue(this)
        }
    }
}

internal object PaymentNotificationFilter {
    fun shouldIgnore(flags: Int, title: String, text: String): Boolean =
        flags and Notification.FLAG_GROUP_SUMMARY != 0 ||
            (title.isBlank() && text.isBlank())
}
