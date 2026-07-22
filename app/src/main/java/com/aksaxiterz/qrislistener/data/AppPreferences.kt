@file:Suppress("DEPRECATION")
@file:android.annotation.SuppressLint("ApplySharedPref")

package com.aksaxiterz.qrislistener.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.aksaxiterz.qrislistener.BuildConfig
import com.aksaxiterz.qrislistener.network.WebhookUrlPolicy
import org.json.JSONArray
import org.json.JSONObject

data class ListenerSettings(
    val webhookUrl: String = DEFAULT_WEBHOOK_URL,
    val webhookToken: String = "",
    val webhookSecret: String = "",
    val allowedPackage: String = DEFAULT_GOPAY_PACKAGE,
    val deviceId: String = DEFAULT_DEVICE_ID,
    val enabled: Boolean = false,
)

val DEFAULT_WEBHOOK_URL: String = BuildConfig.DEFAULT_WEBHOOK_URL
const val DEFAULT_GOPAY_PACKAGE = "com.gojek.gopaymerchant"
const val DEFAULT_DEVICE_ID = "aksa-gopay-primary"

data class NotificationEvent(
    val id: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val amount: Long?,
    val classification: String,
    val attempts: Int = 0,
) {
    fun toJson() = JSONObject().apply {
        put("id", id)
        put("package_name", packageName)
        put("title", title)
        put("text", text)
        put("posted_at", postedAt)
        if (amount != null) put("amount", amount) else put("amount", JSONObject.NULL)
        put("classification", classification)
        put("attempts", attempts)
    }

    companion object {
        fun fromJson(json: JSONObject) = NotificationEvent(
            id = json.getString("id"),
            packageName = json.optString("package_name"),
            title = json.optString("title"),
            text = json.optString("text"),
            postedAt = json.optLong("posted_at"),
            amount = if (json.isNull("amount")) null else json.optLong("amount"),
            classification = json.optString("classification", "observed"),
            attempts = json.optInt("attempts"),
        )
    }
}

data class FailedNotificationEvent(
    val event: NotificationEvent,
    val responseCode: Int,
    val failedAt: Long,
) {
    fun toJson() = JSONObject().apply {
        put("event", event.toJson())
        put("response_code", responseCode)
        put("failed_at", failedAt)
    }

    companion object {
        fun fromJson(json: JSONObject) = FailedNotificationEvent(
            event = NotificationEvent.fromJson(json.getJSONObject("event")),
            responseCode = json.optInt("response_code"),
            failedAt = json.optLong("failed_at"),
        )
    }
}

class AppPreferences(context: Context) {
    private val prefs = securePreferences(context.applicationContext)

    fun settings(): ListenerSettings {
        val storedWebhookUrl = prefs.getString("webhook_url", DEFAULT_WEBHOOK_URL)
            .orEmpty()
            .ifBlank { DEFAULT_WEBHOOK_URL }
        val webhookUrl = storedWebhookUrl.takeIf(WebhookUrlPolicy::isAllowed) ?: DEFAULT_WEBHOOK_URL

        return ListenerSettings(
            webhookUrl = webhookUrl,
            webhookToken = prefs.getString("webhook_token", "").orEmpty(),
            webhookSecret = prefs.getString("webhook_secret", "").orEmpty(),
            allowedPackage = prefs.getString("allowed_package", DEFAULT_GOPAY_PACKAGE).orEmpty().ifBlank { DEFAULT_GOPAY_PACKAGE },
            deviceId = prefs.getString("device_id", DEFAULT_DEVICE_ID).orEmpty().ifBlank { DEFAULT_DEVICE_ID },
            enabled = prefs.getBoolean("enabled", false) && WebhookUrlPolicy.isAllowed(webhookUrl),
        )
    }

    fun save(settings: ListenerSettings) {
        val webhookUrl = settings.webhookUrl.trim()
        prefs.edit()
            .putString("webhook_url", webhookUrl)
            .putString("webhook_token", settings.webhookToken.trim())
            .putString("webhook_secret", settings.webhookSecret.trim())
            .putString("allowed_package", settings.allowedPackage.trim())
            .putString("device_id", settings.deviceId.trim())
            .putBoolean("enabled", settings.enabled && WebhookUrlPolicy.isAllowed(webhookUrl))
            .apply()
    }

    fun deviceId(): String = settings().deviceId

    fun saveLastEvent(event: NotificationEvent) {
        prefs.edit().putString("last_event", event.toJson().toString()).apply()
    }

    fun lastEvent(): NotificationEvent? = prefs.getString("last_event", null)
        ?.let { runCatching { NotificationEvent.fromJson(JSONObject(it)) }.getOrNull() }

    fun observeStatusChanges(onChanged: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in STATUS_KEYS) onChanged()
        }

        prefs.registerOnSharedPreferenceChangeListener(listener)

        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun enqueue(event: NotificationEvent) = synchronized(LOCK) {
        val items = queue().toMutableList()
        if (items.none { it.id == event.id }) items += event
        writeQueue(items)
    }

    fun queue(): List<NotificationEvent> = synchronized(LOCK) {
        val raw = prefs.getString("queue", "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { NotificationEvent.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun removeFromQueue(id: String) = synchronized(LOCK) {
        writeQueue(queue().filterNot { it.id == id })
    }

    fun markAttempt(id: String) = synchronized(LOCK) {
        writeQueue(queue().map { if (it.id == id) it.copy(attempts = it.attempts + 1) else it })
    }

    fun moveToFailed(event: NotificationEvent, responseCode: Int) = synchronized(LOCK) {
        val failures = failedQueue()
            .filterNot { it.event.id == event.id }
            .plus(FailedNotificationEvent(event, responseCode, System.currentTimeMillis()))

        writeFailedQueue(failures)
        writeQueue(queue().filterNot { it.id == event.id })
    }

    fun failedQueue(): List<FailedNotificationEvent> = synchronized(LOCK) {
        val raw = prefs.getString("failed_queue", "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { FailedNotificationEvent.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun retryConfigurationFailures() = synchronized(LOCK) {
        val (recoverable, retained) = failedQueue().partition { it.responseCode in listOf(401, 403, 404) }
        val queued = (queue() + recoverable.map { it.event }).distinctBy { it.id }

        writeQueue(queued)
        writeFailedQueue(retained)
    }

    private fun writeQueue(events: List<NotificationEvent>) {
        val array = JSONArray()
        events.forEach { array.put(it.toJson()) }
        prefs.edit().putString("queue", array.toString()).commit()
    }

    private fun writeFailedQueue(events: List<FailedNotificationEvent>) {
        val array = JSONArray()
        events.forEach { array.put(it.toJson()) }
        prefs.edit().putString("failed_queue", array.toString()).commit()
    }

    companion object {
        private const val LEGACY_PREFS_NAME = "aksa_listener"
        private const val SECURE_PREFS_NAME = "aksa_listener_secure"
        private const val MIGRATION_COMPLETE = "secure_migration_complete"
        private val STATUS_KEYS = setOf("last_event", "queue", "failed_queue")
        private val MIGRATED_KEYS = listOf(
            "webhook_url",
            "webhook_token",
            "webhook_secret",
            "allowed_package",
            "device_id",
            "enabled",
            "last_event",
            "queue",
            "failed_queue",
        )
        private val LOCK = Any()
        @Volatile
        private var cachedPreferences: SharedPreferences? = null

        private fun securePreferences(context: Context): SharedPreferences {
            cachedPreferences?.let { return it }

            return synchronized(LOCK) {
                cachedPreferences ?: run {
                    val masterKey = MasterKey.Builder(context)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build()
                    val encrypted = EncryptedSharedPreferences.create(
                        context,
                        SECURE_PREFS_NAME,
                        masterKey,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                    )

                    migrateLegacyPreferences(context, encrypted)
                    encrypted.also { cachedPreferences = it }
                }
            }
        }

        private fun migrateLegacyPreferences(context: Context, encrypted: SharedPreferences) {
            if (encrypted.getBoolean(MIGRATION_COMPLETE, false)) return

            val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val legacyValues = legacy.all
            val editor = encrypted.edit()

            MIGRATED_KEYS.forEach { key ->
                when (val value = legacyValues[key]) {
                    is String -> editor.putString(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }

            editor.putBoolean(MIGRATION_COMPLETE, true)
            if (editor.commit()) {
                legacy.edit().clear().commit()
            }
        }
    }
}
