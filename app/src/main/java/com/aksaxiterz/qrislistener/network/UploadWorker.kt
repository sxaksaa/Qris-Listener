package com.aksaxiterz.qrislistener.network

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aksaxiterz.qrislistener.data.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val preferences = AppPreferences(applicationContext)
        val settings = preferences.settings()
        val webhookUrl = WebhookUrlPolicy.parseAllowed(settings.webhookUrl)
        if (
            !settings.enabled ||
            webhookUrl == null ||
            settings.webhookToken.isBlank() ||
            settings.webhookSecret.isBlank()
        ) {
            return@withContext Result.failure()
        }
        val deviceId = preferences.deviceId()

        for (event in preferences.queue()) {
            val timestamp = System.currentTimeMillis().toString()
            val body = JSONObject().apply {
                put("event_id", event.id)
                put("type", "qris.notification.received")
                put("device_id", deviceId)
                put("package_name", event.packageName)
                put("title", event.title)
                put("text", event.text)
                put("amount_idr", event.amount)
                put("notification_posted_at", event.postedAt)
                put("sent_at", timestamp.toLong())
            }.toString()
            val signature = hmacSha256(settings.webhookSecret, "$timestamp.$body")
            val responseCode = runCatching {
                val request = Request.Builder()
                    .url(webhookUrl)
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer ${settings.webhookToken}")
                    .header("Content-Type", "application/json")
                    .header("X-Aksa-Device", deviceId)
                    .header("X-Aksa-Timestamp", timestamp)
                    .header("X-Aksa-Signature", "sha256=$signature")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { response -> response.code }
            }.getOrNull()

            when {
                responseCode == null || responseCode == 408 || responseCode == 425 || responseCode == 429 || responseCode >= 500 -> {
                    preferences.markAttempt(event.id)
                    return@withContext Result.retry()
                }
                responseCode in 200..299 -> preferences.removeFromQueue(event.id)
                else -> preferences.moveToFailed(event, responseCode)
            }
        }
        Result.success()
    }

    private fun hmacSha256(secret: String, value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "aksa-qris-webhook-upload"
        private const val PERIODIC_WORK_NAME = "aksa-qris-webhook-safety-net"
        private val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun scheduleSafetyNet(context: Context) {
            val request = PeriodicWorkRequestBuilder<UploadWorker>(15, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancelScheduledWork(context: Context) {
            WorkManager.getInstance(context).apply {
                cancelUniqueWork(UNIQUE_WORK_NAME)
                cancelUniqueWork(PERIODIC_WORK_NAME)
            }
        }
    }
}
