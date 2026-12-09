package com.aksaxiterz.qrislistener.service

import com.aksaxiterz.qrislistener.data.UploadStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ListenerStatus(
    val title: String,
    val detail: String,
    val lastUpload: String,
    val counts: String,
    val healthy: Boolean,
)

fun listenerStatus(
    enabled: Boolean,
    access: Boolean,
    connected: Boolean,
    configured: Boolean,
    queued: Int,
    failed: Int,
    blockedCode: Int?,
    upload: UploadStatus?,
    retryNotBefore: Long,
    now: Long = System.currentTimeMillis(),
): ListenerStatus {
    val title = when {
        !enabled -> "Forwarding is off"
        !configured -> "Complete secure configuration"
        !access -> "Notification access needed"
        blockedCode != null -> "Uploads paused (HTTP $blockedCode)"
        !connected -> "Reconnecting to notifications"
        else -> "Listening for payments"
    }
    val counts = "$queued queued · $failed device issues"
    val detail = when {
        blockedCode == 401 -> "Check the token, signing secret, device ID and phone clock. Save & retry when corrected. Payments stay queued."
        blockedCode != null -> "Check server access and configuration, then Save & retry. Payments stay queued."
        !enabled -> "Saved payments stay on this device until forwarding is enabled."
        !configured -> "Open Secure connection to finish setup."
        !access -> "Grant notification access in Device access."
        !connected -> "Waiting for Android to reconnect the listener. $counts."
        upload?.serverStatus in setOf("unmatched", "ambiguous", "stale", "delivery_pending") -> "Last event needs attention in the website admin. $counts."
        queued > 0 && retryNotBefore > now -> "Server requested a pause until ${statusTime(retryNotBefore)}. $counts."
        queued > 0 -> "$counts. Pending uploads resume when a connection is available."
        failed > 0 -> "$counts. Open Device issues to review failed events."
        else -> "Payments upload on arrival. No pending uploads."
    }
    val lastUpload = when {
        upload == null -> "No server acknowledgement yet."
        upload.responseCode == null -> "Last attempt could not reach the server."
        upload.responseCode !in 200..299 -> "Last attempt: HTTP ${upload.responseCode} at ${statusTime(upload.attemptedAt)}."
        else -> "Last server acknowledgement: ${statusTime(upload.acceptedAt)}."
    }
    return ListenerStatus(title, detail, lastUpload, counts, enabled && access && connected && configured && blockedCode == null)
}

private fun statusTime(timestamp: Long): String =
    SimpleDateFormat("dd MMM, HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
