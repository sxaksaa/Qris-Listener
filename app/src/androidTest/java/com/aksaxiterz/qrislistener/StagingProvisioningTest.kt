package com.aksaxiterz.qrislistener

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.ListenerSettings
import com.aksaxiterz.qrislistener.network.UploadWorker
import com.aksaxiterz.qrislistener.network.WebhookUrlPolicy
import com.aksaxiterz.qrislistener.service.ListenerForegroundService
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StagingProvisioningTest {
    @Test
    fun provisionDisposableStagingConfiguration() {
        val arguments = InstrumentationRegistry.getArguments()
        val webhookUrl = arguments.requireValue("webhookUrl")
        val webhookToken = arguments.requireValue("webhookToken")
        val webhookSecret = arguments.requireValue("webhookSecret")
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertTrue(context.packageName.endsWith(".staging"))
        assertTrue(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(webhookUrl == BuildConfig.DEFAULT_WEBHOOK_URL)
        assertTrue(WebhookUrlPolicy.isAllowed(webhookUrl))
        assertTrue(webhookToken.isNotBlank() && webhookSecret.isNotBlank())
        assertTrue(webhookToken != webhookSecret)

        val preferences = AppPreferences(context)
        val settings = ListenerSettings(
            webhookUrl = webhookUrl,
            webhookToken = webhookToken,
            webhookSecret = webhookSecret,
            allowedPackage = "com.android.shell",
            deviceId = "aksa-gopay-staging",
            enabled = true,
        )
        preferences.save(settings)
        preferences.retryConfigurationFailures()
        UploadWorker.enqueue(context)
        UploadWorker.scheduleSafetyNet(context)
        ListenerForegroundService.start(context)

        val saved = preferences.settings()
        assertTrue(saved.webhookUrl == webhookUrl)
        assertTrue(saved.webhookToken == webhookToken)
        assertTrue(saved.webhookSecret == webhookSecret)
        assertTrue(saved.allowedPackage == "com.android.shell")
        assertTrue(saved.deviceId == "aksa-gopay-staging")
        assertTrue(saved.enabled)
    }

    private fun android.os.Bundle.requireValue(key: String): String =
        requireNotNull(getString(key)).trim().also { require(it.isNotEmpty()) }
}
