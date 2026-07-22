package com.aksaxiterz.qrislistener.network

import com.aksaxiterz.qrislistener.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookUrlPolicyReleaseTest {
    @Test
    fun releaseRequiresHttps() {
        assertFalse(BuildConfig.STAGING_LOOPBACK_ONLY)
        assertTrue(
            WebhookUrlPolicy.isAllowed(
                "https://aksaxiterz.com/api/payments/gopay-qris/notifications",
            ),
        )
        assertFalse(
            WebhookUrlPolicy.isAllowed(
                "http://127.0.0.1:8087/api/payments/gopay-qris/notifications",
            ),
        )
    }
}
