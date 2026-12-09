package com.aksaxiterz.qrislistener.network

import com.aksaxiterz.qrislistener.data.ListenerSettings
import com.aksaxiterz.qrislistener.data.NotificationEvent
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class WebhookResponse(val code: Int, val status: String = "", val retryNotBefore: Long? = null) {
    val retryable: Boolean
        get() = code == 408 || code == 425 || code == 429 || code >= 500
}

internal object WebhookClient {
    // Shared across drains; an empty queue never creates a network client or connection.
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    suspend fun send(settings: ListenerSettings, event: NotificationEvent): WebhookResponse {
        val timestamp = System.currentTimeMillis()
        val body = JSONObject().apply {
            put("event_id", event.id)
            put("type", "qris.notification.received")
            put("device_id", settings.deviceId)
            put("package_name", event.packageName)
            put("title", event.title)
            put("text", event.text)
            put("amount_idr", event.amount)
            put("notification_posted_at", event.postedAt)
            put("sent_at", timestamp)
        }.toString()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(settings.webhookSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = mac.doFinal("$timestamp.$body".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val request = Request.Builder()
            .url(requireNotNull(WebhookUrlPolicy.parseAllowed(settings.webhookUrl)))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer ${settings.webhookToken}")
            .header("X-Aksa-Device", settings.deviceId)
            .header("X-Aksa-Timestamp", timestamp.toString())
            .header("X-Aksa-Signature", "sha256=$signature")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            // Retain only the small status field, never arbitrary response bodies.
                            val status = if (it.isSuccessful) runCatching {
                                val payload = JSONObject(it.peekBody(4096).string())
                                if (payload.optBoolean("delivery_pending")) "delivery_pending"
                                else payload.optString("status").take(64)
                            }.getOrDefault("") else ""
                            WebhookResponse(it.code, status, RetryAfter.notBefore(it.header("Retry-After"), System.currentTimeMillis()))
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
    }
}
