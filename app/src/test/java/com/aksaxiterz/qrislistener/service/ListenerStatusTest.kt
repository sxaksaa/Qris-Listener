package com.aksaxiterz.qrislistener.service

import com.aksaxiterz.qrislistener.data.UploadStatus
import org.junit.Assert.*
import org.junit.Test

class ListenerStatusTest {
    @Test
    fun permissionAloneDoesNotClaimThatTheListenerIsConnected() {
        val status = listenerStatus(true, true, false, true, 2, 0, null, null, 0)
        assertFalse(status.healthy)
        assertEquals("Reconnecting to notifications", status.title)
        assertEquals("2 queued · 0 device issues", status.counts)
    }

    @Test
    fun rejectedCredentialsRemainVisibleEvenWhileNotificationsAreConnected() {
        val status = listenerStatus(true, true, true, true, 4, 0, 401, null, 0)
        assertFalse(status.healthy)
        assertEquals("Uploads paused (HTTP 401)", status.title)
        assertTrue(status.detail.contains("Save & retry"))
        assertEquals("4 queued · 0 device issues", status.counts)
    }

    @Test
    fun aServerAcknowledgementDoesNotHideReconciliationNeeds() {
        val upload = UploadStatus(1_000, 202, "unmatched", 1_000)
        val status = listenerStatus(true, true, true, true, 0, 0, null, upload, 0)
        assertTrue(status.detail.contains("website admin"))
        assertTrue(status.lastUpload.contains("Last server acknowledgement"))
    }

    @Test
    fun normalStatusHasNoInventedServerAcknowledgement() {
        val status = listenerStatus(true, true, true, true, 0, 0, null, null, 0)
        assertTrue(status.healthy)
        assertEquals("No server acknowledgement yet.", status.lastUpload)
    }
}
