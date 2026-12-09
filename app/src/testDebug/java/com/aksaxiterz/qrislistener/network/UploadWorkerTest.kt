package com.aksaxiterz.qrislistener.network

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.aksaxiterz.qrislistener.data.AppPreferences
import com.aksaxiterz.qrislistener.data.ListenerSettings
import com.aksaxiterz.qrislistener.data.NotificationEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UploadWorkerTest {
    private lateinit var context: Context
    private lateinit var preferences: AppPreferences
    private lateinit var server: MockWebServer
    private var deferredSchedules = 0
    private var clockOffsetMs = 0L

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        preferences = AppPreferences(context.getSharedPreferences("test-queue", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        })
        preferences.save(ListenerSettings(webhookToken = "test-token", webhookSecret = "test-secret", enabled = true))
        server = MockWebServer()
        server.start(8087)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun signsExactRequestAndPersistsServerOutcomeWithoutReplayingAcknowledgedEvent() = runBlocking {
        val event = event("first")
        assertTrue(preferences.enqueue(event))
        assertFalse(preferences.enqueue(event))
        server.enqueue(MockResponse().setResponseCode(202).setBody("{\"status\":\"unmatched\"}"))

        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        val body = request.body.readUtf8()
        val timestamp = requireNotNull(request.getHeader("X-Aksa-Timestamp"))
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("test-secret".toByteArray(), "HmacSHA256"))
        val signature = mac.doFinal("$timestamp.$body".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("Bearer test-token", request.getHeader("Authorization"))
        assertEquals("sha256=$signature", request.getHeader("X-Aksa-Signature"))
        assertEquals(timestamp.toLong(), JSONObject(body).getLong("sent_at"))
        assertEquals(event.id, JSONObject(body).getString("event_id"))
        assertTrue(preferences.queue().isEmpty())
        assertEquals("unmatched", preferences.uploadStatus()?.serverStatus)
        assertFalse(preferences.enqueue(event))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun transientFailureKeepsEventAndRetriesWithTheSameIdentity() = runBlocking {
        val event = event("retry")
        preferences.enqueue(event)
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
        assertEquals(1, preferences.queue().single().attempts)
        assertEquals(503, preferences.uploadStatus()?.responseCode)
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        val ids = (1..2).map { JSONObject(requireNotNull(server.takeRequest()).body.readUtf8()).getString("event_id") }
        assertEquals(listOf(event.id, event.id), ids)
        assertTrue(preferences.queue().isEmpty())
    }

    @Test
    fun throttlingRetainsTheEventForBackoff() = runBlocking {
        preferences.enqueue(event("throttled"))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
        assertEquals(1, preferences.queue().size)
        assertTrue(preferences.failedQueue().isEmpty())
    }

    @Test
    fun retryAfterSchedulesOneDelayedResumeAndBlocksNewAndRecoveryUploads() = runBlocking {
        preferences.enqueue(event("throttled-first"))
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "120"))
        val before = System.currentTimeMillis()
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertTrue(preferences.retryNotBefore() >= before + 120_000)
        assertEquals(1, deferredSchedules)
        preferences.enqueue(event("arrived-during-pause"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, server.requestCount)
        assertEquals(2, preferences.queue().size)
        assertEquals(1, preferences.queue().first().attempts)
        assertTrue(preferences.failedQueue().isEmpty())
        val reopened = AppPreferences(context.getSharedPreferences("test-queue", Context.MODE_PRIVATE))
        assertEquals(preferences.retryNotBefore(), reopened.retryNotBefore())
    }

    @Test
    fun resumesTheSameEventsAfterTheServerDeadline() = runBlocking {
        preferences.enqueue(event("paused"))
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "60"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        clockOffsetMs = 61_000L
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(2, server.requestCount)
        assertTrue(preferences.queue().isEmpty())
        assertEquals(0L, preferences.retryNotBefore())
    }

    @Test
    fun neverFollowsRedirectsWithWebhookCredentials() = runBlocking {
        preferences.enqueue(event("redirect"))
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/other")))
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, server.requestCount)
        assertEquals(307, preferences.failedQueue().single().responseCode)
    }

    @Test
    fun credentialChangesClearOldConnectionEvidenceWithoutLosingPendingEvents() {
        preferences.acknowledge("old", 200, "paid")
        preferences.enqueue(event("pending"))
        assertNotNull(preferences.uploadStatus())
        preferences.save(preferences.settings().copy(webhookToken = "replacement-token"))
        assertNull(preferences.uploadStatus())
        assertEquals(1, preferences.queue().size)
    }

    @Test
    fun acceptedPaymentCanStillRequireLicenseDelivery() = runBlocking {
        preferences.enqueue(event("awaiting-stock"))
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\",\"delivery_pending\":true}"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals("delivery_pending", preferences.uploadStatus()?.serverStatus)
        assertTrue(preferences.queue().isEmpty())
    }

    @Test
    fun configurationFailurePausesTheQueueUntilAnExplicitSave() = runBlocking {
        val rejected = event("rejected")
        preferences.enqueue(rejected)
        preferences.enqueue(event("next"))
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(2, preferences.queue().size)
        assertEquals(401, preferences.configurationBlockedCode())
        assertEquals(1, server.requestCount)
        assertTrue(preferences.failedQueue().isEmpty())
        assertFalse(preferences.enqueue(rejected))
        preferences.enqueue(event("arrived-while-paused"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, server.requestCount)
        val reopened = AppPreferences(context.getSharedPreferences("test-queue", Context.MODE_PRIVATE))
        assertEquals(401, reopened.configurationBlockedCode())
        preferences.save(preferences.settings())
        assertNull(preferences.configurationBlockedCode())
        repeat(3) { server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}")) }
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertTrue(preferences.queue().isEmpty())
        assertTrue(preferences.failedQueue().isEmpty())
    }

    @Test
    fun anOldCredentialRejectionCannotPauseTheNewConfiguration() = runBlocking {
        preferences.enqueue(event("changed-credentials"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (server.requestCount == 1) {
                    preferences.save(preferences.settings().copy(webhookToken = "new-token"))
                    return MockResponse().setResponseCode(401)
                }
                return MockResponse().setBody("{\"status\":\"paid\"}")
            }
        }
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertNull(preferences.configurationBlockedCode())
        assertEquals(2, server.requestCount)
        assertTrue(preferences.queue().isEmpty())
    }

    @Test
    fun invalidPayloadStillMovesAsideWithoutPausingOtherPayments() = runBlocking {
        preferences.enqueue(event("invalid"))
        preferences.enqueue(event("valid"))
        server.enqueue(MockResponse().setResponseCode(422))
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}"))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, preferences.failedQueue().size)
        assertTrue(preferences.queue().isEmpty())
        assertNull(preferences.configurationBlockedCode())
    }

    @Test
    fun drainsEventsAddedWhileARequestIsInFlight() = runBlocking {
        preferences.enqueue(event("first"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (server.requestCount == 1) preferences.enqueue(event("arrived-later"))
                return MockResponse().setBody("{\"status\":\"paid\"}")
            }
        }
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(2, server.requestCount)
        assertTrue(preferences.queue().isEmpty())
    }

    @Test
    fun disabledForwardingNeverUploadsOrRemovesPendingEvents() = runBlocking {
        preferences.enqueue(event("disabled"))
        preferences.save(preferences.settings().copy(enabled = false))
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        assertEquals(1, preferences.queue().size)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun concurrentDrainsUploadEachEventOnce() = runBlocking {
        preferences.enqueue(event("concurrent"))
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}").setBodyDelay(100, TimeUnit.MILLISECONDS))
        val first = async { worker().doWork() }
        val second = async { worker().doWork() }
        assertEquals(ListenableWorker.Result.success(), first.await())
        assertEquals(ListenableWorker.Result.success(), second.await())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellingAnUploadPreservesTheEventForRecovery() = runBlocking {
        preferences.enqueue(event("cancelled"))
        server.enqueue(MockResponse().setBody("{\"status\":\"paid\"}").setHeadersDelay(5, TimeUnit.SECONDS))
        val upload = async { worker().doWork() }
        // Wait off the coroutine thread so the worker can start.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
        }
        upload.cancelAndJoin()
        assertEquals(1, preferences.queue().size)
        assertNull(preferences.uploadStatus())
    }

    private fun worker(): UploadWorker = TestListenableWorkerBuilder<UploadWorker>(context)
        .setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                UploadWorker(appContext, workerParameters, preferences, now = { System.currentTimeMillis() + clockOffsetMs }) { deferredSchedules++ }
        })
        .build()

    private fun event(id: String) = NotificationEvent(
        id = id.padEnd(64, '0'),
        packageName = "com.gojek.gopaymerchant",
        title = "Pembayaran QRIS statis diterima",
        text = "Rp 50.123 di Aksa Xiterz.",
        postedAt = System.currentTimeMillis(),
        amount = 50_123,
        classification = "success",
    )
}
