package com.aksaxiterz.qrislistener.network

import androidx.work.WorkInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadSchedulingTest {
    @Test
    fun doesNotAddJobsWhileWaitingForNetworkOrBackoff() {
        assertFalse(needsUploadSuccessor(listOf(WorkInfo.State.ENQUEUED)))
    }

    @Test
    fun keepsOneSuccessorForAnEventArrivingAtTheEndOfADrain() {
        assertTrue(needsUploadSuccessor(listOf(WorkInfo.State.RUNNING)))
        assertFalse(needsUploadSuccessor(listOf(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)))
    }

    @Test
    fun canRecoverAfterCompletionFailureOrCancellation() {
        assertTrue(needsUploadSuccessor(emptyList()))
        assertTrue(needsUploadSuccessor(listOf(WorkInfo.State.SUCCEEDED)))
        assertTrue(needsUploadSuccessor(listOf(WorkInfo.State.FAILED, WorkInfo.State.CANCELLED)))
    }
}
