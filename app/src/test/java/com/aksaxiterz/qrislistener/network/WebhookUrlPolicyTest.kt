package com.aksaxiterz.qrislistener.network

import com.aksaxiterz.qrislistener.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookUrlPolicyTest {
    @Test
    fun acceptsOnlyTheEndpointPinnedAtBuildTime() {
        assertTrue(WebhookUrlPolicy.isAllowed(BuildConfig.DEFAULT_WEBHOOK_URL))
        assertEquals(
            BuildConfig.DEFAULT_WEBHOOK_URL,
            WebhookUrlPolicy.parseAllowed("  ${BuildConfig.DEFAULT_WEBHOOK_URL}  ")?.toString(),
        )

        assertFalse(WebhookUrlPolicy.isAllowed("https://example.com/webhook"))
        assertNull(WebhookUrlPolicy.parseAllowed("${BuildConfig.DEFAULT_WEBHOOK_URL}/"))
    }
}
