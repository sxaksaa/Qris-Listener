package com.aksaxiterz.qrislistener.listener

import android.app.Notification
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentNotificationFilterTest {
    @Test
    fun onlyProcessesExactConfiguredPackage() {
        assertTrue(PaymentNotificationFilter.acceptsPackage("com.gojek.gopaymerchant", "com.gojek.gopaymerchant"))
        assertFalse(PaymentNotificationFilter.acceptsPackage("com.example.chat", "com.gojek.gopaymerchant"))
        assertFalse(PaymentNotificationFilter.acceptsPackage("com.gojek.gopaymerchant.fake", "com.gojek.gopaymerchant"))
        assertFalse(PaymentNotificationFilter.acceptsPackage("com.example.chat", ""))
    }

    @Test
    fun ignoresGroupSummaryEvenWhenItContainsText() {
        assertTrue(
            PaymentNotificationFilter.shouldIgnore(
                Notification.FLAG_GROUP_SUMMARY,
                "Pembayaran QRIS statis diterima",
                "Rp 55.923 di Aksa Xiterz.",
            ),
        )
    }

    @Test
    fun ignoresCompletelyBlankNotification() {
        assertTrue(PaymentNotificationFilter.shouldIgnore(0, " ", ""))
    }

    @Test
    fun keepsRealPaymentNotification() {
        assertFalse(
            PaymentNotificationFilter.shouldIgnore(
                0,
                "Pembayaran QRIS statis diterima",
                "Rp 55.923 di Aksa Xiterz.",
            ),
        )
    }
}
