package com.aksaxiterz.qrislistener

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.NotificationEvent
import com.aksaxiterz.qrislistener.network.UploadWorker
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class StagingRetryInjectionTest {
    @Test
    fun clearSyntheticQueueForStagingTest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = AppPreferences(context)

        assertTrue(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(context.packageName.endsWith(".staging"))

        UploadWorker.cancelScheduledWork(context)
        preferences.queue().forEach { preferences.removeFromQueue(it.id) }
        UploadWorker.scheduleSafetyNet(context)

        assertTrue(preferences.queue().isEmpty())
    }

    @Test
    fun enqueueSyntheticEventForOfflineRetryTest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val arguments = InstrumentationRegistry.getArguments()
        val amount = requireNotNull(arguments.getString("amount")).toLong()
        val postedAt = System.currentTimeMillis()
        val eventId = MessageDigest.getInstance("SHA-256")
            .digest("staging-retry|$amount|$postedAt".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val formattedAmount = NumberFormat.getNumberInstance(Locale("id", "ID")).format(amount)
        val event = NotificationEvent(
            id = eventId,
            packageName = "com.android.shell",
            title = "Pembayaran QRIS statis diterima",
            text = "Rp $formattedAmount di Aksa Xiterz.",
            postedAt = postedAt,
            amount = amount,
            classification = "success",
        )
        val preferences = AppPreferences(context)

        assertTrue(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(context.packageName.endsWith(".staging"))
        assertTrue(preferences.settings().enabled)
        assertTrue(preferences.settings().allowedPackage == "com.android.shell")

        preferences.saveLastEvent(event)
        preferences.enqueue(event)
        UploadWorker.enqueue(context)

        assertTrue(preferences.queue().any { it.id == eventId && it.amount == amount })
    }
}
