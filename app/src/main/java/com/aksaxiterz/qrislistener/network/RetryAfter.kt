package com.aksaxiterz.qrislistener.network

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal object RetryAfter {
    private val maximumDelayMs = TimeUnit.HOURS.toMillis(24)

    fun notBefore(value: String?, now: Long): Long? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val delay = if (text.all { it in '0'..'9' }) {
            // Huge but syntactically valid values saturate rather than overflowing.
            val seconds = text.toLongOrNull() ?: Long.MAX_VALUE
            seconds.coerceAtMost(TimeUnit.MILLISECONDS.toSeconds(maximumDelayMs)) * 1000
        } else {
            val date = runCatching {
                ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            }.getOrNull() ?: return null
            if (date <= now) return null
            (date - now).coerceAtMost(maximumDelayMs)
        }
        if (delay <= 0) return null
        return if (now > Long.MAX_VALUE - delay) Long.MAX_VALUE else now + delay
    }
}
