package com.aksaxiterz.qrislistener

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.ListenerSettings
import com.aksaxiterz.qrislistener.data.NotificationEvent
import com.aksaxiterz.qrislistener.network.UploadWorker
import com.aksaxiterz.qrislistener.service.ListenerForegroundService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

/** Run only with the signed optimized staging APK and scripts/staging_webhook.py over adb reverse. */
@RunWith(AndroidJUnit4::class)
class OptimizedUploadSmokeTest {
    @Test
    fun optimizedAppUploadsAndResumesAfterServerCooldown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(context.packageName == "com.aksaxiterz.qrislistener.optimized.staging")
        val preferences = AppPreferences(context)
        preferences.save(ListenerSettings(
            webhookToken = "staging-smoke-token",
            webhookSecret = "staging-smoke-secret",
            allowedPackage = "com.android.shell",
            deviceId = "staging-smoke-device",
            enabled = true,
        ))
        try {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ListenerForegroundService.start(context)
            preferences.enqueue(event(333_001))
            UploadWorker.enqueue(context)
            waitFor("first signed upload") { preferences.queue().isEmpty() }
            assertEquals(200, preferences.uploadStatus()?.responseCode)

            preferences.enqueue(event(333_002))
            UploadWorker.enqueue(context)
            waitFor("persisted server cooldown") { preferences.retryNotBefore() > System.currentTimeMillis() }
            assertEquals(429, preferences.uploadStatus()?.responseCode)
            preferences.enqueue(event(333_003))
            UploadWorker.enqueue(context)
            waitFor("resumed payments") { preferences.queue().isEmpty() }
            assertEquals(200, preferences.uploadStatus()?.responseCode)
            assertTrue(preferences.failedQueue().isEmpty())
        } finally {
            preferences.save(preferences.settings().copy(enabled = false))
            UploadWorker.cancelScheduledWork(context)
            ListenerForegroundService.stop(context)
        }
    }

    private fun waitFor(label: String, predicate: () -> Boolean) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 30_000
        while (!predicate() && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
        assertTrue("Timed out waiting for $label", predicate())
    }

    private fun event(amount: Long): NotificationEvent {
        val now = System.currentTimeMillis()
        val id = MessageDigest.getInstance("SHA-256").digest("smoke|$amount|$now".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return NotificationEvent(id, "com.android.shell", "Pembayaran QRIS statis diterima", "Rp $amount di Aksa Xiterz.", now, amount, "success")
    }
}
