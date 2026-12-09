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
    val configurationRevision: Long = 0,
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

data class UploadStatus(
    val attemptedAt: Long,
    val responseCode: Int?,
    val serverStatus: String,
    val acceptedAt: Long,
)

class AppPreferences internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(securePreferences(context.applicationContext))

    fun settings(): ListenerSettings {
        val storedWebhookUrl = prefs.getString("webhook_url", DEFAULT_WEBHOOK_URL)
            .orEmpty()
            .ifBlank { DEFAULT_WEBHOOK_URL }
        val webhookUrl = storedWebhookUrl.takeIf(WebhookUrlPolicy::isAllowed) ?: DEFAULT_WEBHOOK_URL

        return ListenerSettings(
            webhookUrl = webhookUrl,
            webhookToken = prefs.getString("webhook_token", "").orEmpty(),
            webhookSecret = prefs.getString("webhook_secret", "").orEmpty(),
            allowedPackage = allowedPackage(),
            deviceId = prefs.getString("device_id", DEFAULT_DEVICE_ID).orEmpty().ifBlank { DEFAULT_DEVICE_ID },
            enabled = prefs.getBoolean("enabled", false) && WebhookUrlPolicy.isAllowed(webhookUrl),
            configurationRevision = prefs.getLong("configuration_revision", 0),
        )
    }

    fun allowedPackage(): String = prefs.getString("allowed_package", DEFAULT_GOPAY_PACKAGE)
        .orEmpty().ifBlank { DEFAULT_GOPAY_PACKAGE }

    fun save(settings: ListenerSettings) = synchronized(LOCK) {
        val webhookUrl = settings.webhookUrl.trim()
        val connectionChanged = this.settings().let { previous ->
            previous.webhookUrl != webhookUrl ||
                previous.webhookToken != settings.webhookToken.trim() ||
                previous.webhookSecret != settings.webhookSecret.trim() ||
                previous.deviceId != settings.deviceId.trim()
        }
        val editor = prefs.edit()
            .putString("webhook_url", webhookUrl)
            .putString("webhook_token", settings.webhookToken.trim())
            .putString("webhook_secret", settings.webhookSecret.trim())
            .putString("allowed_package", settings.allowedPackage.trim())
            .putString("device_id", settings.deviceId.trim())
            .putBoolean("enabled", settings.enabled && WebhookUrlPolicy.isAllowed(webhookUrl))
            .putLong("configuration_revision", prefs.getLong("configuration_revision", 0) + 1)
            .remove("configuration_blocked_code")
        if (connectionChanged) {
            editor.remove("upload_attempted_at").remove("upload_accepted_at")
                .remove("upload_response_code").remove("upload_server_status")
        }
        editor.apply()
    }

    fun deviceId(): String = settings().deviceId

    fun saveLastEvent(event: NotificationEvent) {
        val value = event.toJson().toString()
        if (prefs.getString("last_event", null) != value) {
            prefs.edit().putString("last_event", value).apply()
        }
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

    fun enqueue(event: NotificationEvent): Boolean = synchronized(LOCK) {
        val items = queue().toMutableList()
        if (items.any { it.id == event.id } ||
            failedQueue().any { it.event.id == event.id } ||
            acknowledgedIds().contains(event.id)
        ) return@synchronized false
        items += event
        writeQueue(items)
        true
    }

    fun uploadStatus(): UploadStatus? {
        val attemptedAt = prefs.getLong("upload_attempted_at", 0)
        if (attemptedAt == 0L) return null
        return UploadStatus(
            attemptedAt = attemptedAt,
            responseCode = prefs.getInt("upload_response_code", 0).takeIf { it != 0 },
            serverStatus = prefs.getString("upload_server_status", "").orEmpty(),
            acceptedAt = prefs.getLong("upload_accepted_at", 0),
        )
    }

    fun recordUploadFailure(responseCode: Int?) {
        prefs.edit()
            .putLong("upload_attempted_at", System.currentTimeMillis())
            .putInt("upload_response_code", responseCode ?: 0)
            .putString("upload_server_status", "")
            .apply()
    }

    fun retryNotBefore(): Long = prefs.getLong("upload_retry_not_before", 0).coerceAtLeast(0)

    fun configurationBlockedCode(): Int? = prefs.getInt("configuration_blocked_code", 0)
        .takeIf { it in CONFIGURATION_ERRORS }

    fun pauseForConfiguration(responseCode: Int, revision: Long): Boolean = synchronized(LOCK) {
        require(responseCode in CONFIGURATION_ERRORS)
        // A rejection for credentials edited during the request must not pause the new configuration.
        if (prefs.getLong("configuration_revision", 0) != revision) return@synchronized false
        check(prefs.edit()
            .putInt("configuration_blocked_code", responseCode)
            .putLong("upload_attempted_at", System.currentTimeMillis())
            .putInt("upload_response_code", responseCode)
            .putString("upload_server_status", "")
            .commit()) { "Could not persist configuration pause" }
        true
    }

    fun deferUploadsUntil(notBefore: Long) = synchronized(LOCK) {
        check(prefs.edit().putLong("upload_retry_not_before", maxOf(retryNotBefore(), notBefore)).commit()) {
            "Could not persist webhook retry deadline"
        }
    }

    fun acknowledge(id: String, responseCode: Int, serverStatus: String) = synchronized(LOCK) {
        val now = System.currentTimeMillis()
        val recentIds = (acknowledgedIds().filterNot { it == id } + id).takeLast(256)
        // Queue removal and the acknowledgement are committed together before another event is sent.
        check(prefs.edit()
            .putString("queue", eventsJson(queue().filterNot { it.id == id }))
            .putString("acknowledged_ids", JSONArray(recentIds).toString())
            .putLong("upload_attempted_at", now)
            .putLong("upload_accepted_at", now)
            .putInt("upload_response_code", responseCode)
            .putString("upload_server_status", serverStatus.take(64))
            .remove("upload_retry_not_before")
            .commit()) { "Could not persist webhook acknowledgement" }
    }

    private fun acknowledgedIds(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("acknowledged_ids", "[]"))
        (0 until array.length()).map(array::getString)
    }.getOrDefault(emptyList())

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

        val array = JSONArray()
        failures.forEach { array.put(it.toJson()) }
        check(prefs.edit()
            .putString("failed_queue", array.toString())
            .putString("queue", eventsJson(queue().filterNot { it.id == event.id }))
            .commit()) { "Could not persist failed webhook" }
    }

    fun failedQueue(): List<FailedNotificationEvent> = synchronized(LOCK) {
        val raw = prefs.getString("failed_queue", "[]") ?: "[]"
        runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { FailedNotificationEvent.fromJson(array.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun retryConfigurationFailures() = synchronized(LOCK) {
        val (recoverable, retained) = failedQueue().partition { it.responseCode in CONFIGURATION_ERRORS }
        if (recoverable.isEmpty()) return@synchronized
        val queued = (queue() + recoverable.map { it.event }).distinctBy { it.id }
        val failures = JSONArray()
        retained.forEach { failures.put(it.toJson()) }
        check(prefs.edit()
            .putString("queue", eventsJson(queued))
            .putString("failed_queue", failures.toString())
            .commit()) { "Could not persist retried webhooks" }
    }

    private fun eventsJson(events: List<NotificationEvent>): String {
        val array = JSONArray()
        events.forEach { array.put(it.toJson()) }
        return array.toString()
    }

    private fun writeQueue(events: List<NotificationEvent>) {
        check(prefs.edit().putString("queue", eventsJson(events)).commit()) {
            "Could not persist webhook queue"
        }
    }

    companion object {
        private const val LEGACY_PREFS_NAME = "aksa_listener"
        private const val SECURE_PREFS_NAME = "aksa_listener_secure"
        private const val MIGRATION_COMPLETE = "secure_migration_complete"
        val CONFIGURATION_ERRORS = setOf(401, 403, 404)
        private val STATUS_KEYS = setOf("last_event", "queue", "failed_queue", "upload_attempted_at", "upload_retry_not_before", "configuration_blocked_code", "configuration_revision", "enabled")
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
