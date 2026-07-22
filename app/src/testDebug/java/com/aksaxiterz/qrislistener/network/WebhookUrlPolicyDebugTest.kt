package com.aksaxiterz.qrislistener.network

import com.aksaxiterz.qrislistener.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookUrlPolicyDebugTest {
    @Test
    fun stagingAcceptsOnlyExactUsbLoopbackEndpoint() {
        assertTrue(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(WebhookUrlPolicy.isAllowed(BuildConfig.DEFAULT_WEBHOOK_URL))

        listOf(
            "http://localhost:8087/api/payments/gopay-qris/notifications",
            "http://127.0.0.1:8000/api/payments/gopay-qris/notifications",
            "http://127.0.0.1:8087/api/payments/gopay-qris/notifications/",
            "http://127.0.0.1:8087/api/payments/gopay-qris/notifications?debug=1",
            "http://127.0.0.1:8087/api/payments/gopay-qris/notifications#debug",
            "https://aksaxiterz.com/api/payments/gopay-qris/notifications",
        ).forEach { assertFalse(WebhookUrlPolicy.isAllowed(it)) }
    }
}
