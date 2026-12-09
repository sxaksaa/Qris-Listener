package com.aksaxiterz.qrislistener.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

class RetryAfterTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()

    @Test
    fun acceptsDelaySecondsAndHttpDate() {
        assertEquals(now + 120_000, RetryAfter.notBefore("120", now))
        assertEquals(now + 120_000, RetryAfter.notBefore("Wed, 09 Dec 2026 12:02:00 GMT", now))
        assertEquals(now + 120_000, RetryAfter.notBefore(" 120 ", now))
    }

    @Test
    fun invalidZeroAndExpiredValuesFallBackToNormalBackoff() {
        listOf(null, "", "-1", "0", "1.5", "later", "Wed, 09 Dec 2026 11:59:00 GMT").forEach {
            assertNull(RetryAfter.notBefore(it, now))
        }
    }

    @Test
    fun unreasonableWaitsAreBoundedAndCannotOverflow() {
        val maximum = now + TimeUnit.HOURS.toMillis(24)
        assertEquals(maximum, RetryAfter.notBefore("99999999999999999999999999", now))
        assertEquals(maximum, RetryAfter.notBefore("Fri, 11 Dec 2026 12:00:00 GMT", now))
        assertEquals(Long.MAX_VALUE, RetryAfter.notBefore("120", Long.MAX_VALUE - 1))
    }
}
