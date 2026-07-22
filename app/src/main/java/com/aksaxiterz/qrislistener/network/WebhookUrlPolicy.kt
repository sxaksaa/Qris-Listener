package com.aksaxiterz.qrislistener.network

import com.aksaxiterz.qrislistener.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object WebhookUrlPolicy {
    fun isAllowed(value: String): Boolean = parseAllowed(value) != null

    fun parseAllowed(value: String): HttpUrl? {
        val normalized = value.trim()
        val parsed = normalized.toHttpUrlOrNull() ?: return null

        return if (BuildConfig.STAGING_LOOPBACK_ONLY) {
            parsed.takeIf { normalized == BuildConfig.DEFAULT_WEBHOOK_URL }
        } else {
            parsed.takeIf { it.isHttps }
        }
    }
}
