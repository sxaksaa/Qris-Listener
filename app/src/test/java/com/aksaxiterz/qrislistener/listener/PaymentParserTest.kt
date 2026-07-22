package com.aksaxiterz.qrislistener.listener

import org.junit.Assert.assertEquals
import org.junit.Test

class PaymentParserTest {
    @Test
    fun parsesRealGoPayStaticQrisNotification() {
        val parsed = PaymentParser.parse(
            "Pembayaran QRIS statis diterima",
            "Rp 1 di Aksa Xiterz.",
        )

        assertEquals("success", parsed.classification)
        assertEquals(1L, parsed.amount)
    }

    @Test
    fun parsesDynamicQrisVariant() {
        val parsed = PaymentParser.parse(
            "Pembayaran QRIS dinamis diterima",
            "Rp 50.123 di Aksa Xiterz.",
        )

        assertEquals("success", parsed.classification)
        assertEquals(50_123L, parsed.amount)
    }

    @Test
    fun failureWordsOverrideSuccessWording() {
        val parsed = PaymentParser.parse(
            "Pembayaran QRIS statis diterima",
            "Pembayaran Rp 50.123 dibatalkan",
        )

        assertEquals("rejected", parsed.classification)
    }

    @Test
    fun genericSuccessNotificationIsNotForwarded() {
        val parsed = PaymentParser.parse(
            "Pembayaran berhasil",
            "Rp 50.123 telah diterima",
        )

        assertEquals("observed", parsed.classification)
    }

    @Test
    fun canonicalTextPrefersExactBigTextWithoutAppendingSubtext() {
        val text = PaymentParser.canonicalText(
            "Pembayaran diterima",
            "Rp 50.123 di Aksa Xiterz.",
        )

        assertEquals("Rp 50.123 di Aksa Xiterz.", text)
        assertEquals("success", PaymentParser.parse("Pembayaran QRIS statis diterima", text).classification)
    }
}
