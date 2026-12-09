package com.aksaxiterz.qrislistener.network

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.aksaxiterz.qrislistener.data.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class UploadWorker internal constructor(
    context: Context,
    params: WorkerParameters,
    private val preferences: AppPreferences,
    private val now: () -> Long = System::currentTimeMillis,
    private val resumeUploads: () -> Unit = { enqueue(context) },
) : CoroutineWorker(context, params) {
    constructor(context: Context, params: WorkerParameters) : this(context, params, AppPreferences(context))

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Recovery and immediate work have different names; serialize both drains.
        drainMutex.withLock { drainQueue() }
    }

    private suspend fun drainQueue(): Result {
        val deadline = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(2)
        while (true) {
            currentCoroutineContext().ensureActive()
            val settings = preferences.settings()
            if (!settings.enabled) return Result.success()
            if (preferences.configurationBlockedCode() != null) return Result.success()
            if (!WebhookUrlPolicy.isAllowed(settings.webhookUrl) ||
                settings.webhookToken.isBlank() || settings.webhookSecret.isBlank()
            ) return Result.failure()

            // Include events arriving while another request is in flight.
            val event = preferences.queue().firstOrNull() ?: return Result.success()
            if (preferences.retryNotBefore() > now()) {
                resumeUploads()
                return Result.success()
            }
            if (SystemClock.elapsedRealtime() >= deadline) return Result.retry()
            val response = try {
                WebhookClient.send(settings, event)
            } catch (_: IOException) {
                preferences.recordUploadFailure(null)
                preferences.markAttempt(event.id)
                return Result.retry()
            }
            currentCoroutineContext().ensureActive()
            when {
                response.code in AppPreferences.CONFIGURATION_ERRORS -> {
                    preferences.markAttempt(event.id)
                    if (preferences.pauseForConfiguration(response.code, settings.configurationRevision)) {
                        return Result.success()
                    }
                }
                response.retryable -> {
                    preferences.recordUploadFailure(response.code)
                    preferences.markAttempt(event.id)
                    response.retryNotBefore?.takeIf { it > now() }?.let {
                        preferences.deferUploadsUntil(it)
                        resumeUploads()
                        return Result.success()
                    }
                    return Result.retry()
                }
                response.code in 200..299 ->
                    preferences.acknowledge(event.id, response.code, response.status)
                else -> {
                    preferences.recordUploadFailure(response.code)
                    preferences.moveToFailed(event, response.code)
                }
            }
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "aksa-qris-webhook-upload"
        private const val PERIODIC_WORK_NAME = "aksa-qris-webhook-safety-net"
        private val drainMutex = Mutex()
        private val schedulingExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "qris-upload-scheduler").apply { isDaemon = true }
        }
        private val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun enqueue(context: Context) {
            val appContext = context.applicationContext
            schedule {
                val preferences = AppPreferences(appContext)
                if (!preferences.settings().enabled || preferences.queue().isEmpty() || preferences.configurationBlockedCode() != null) return@schedule
                val manager = WorkManager.getInstance(appContext)
                val states = manager.getWorkInfosForUniqueWork(UNIQUE_WORK_NAME).get()
                if (!needsUploadSuccessor(states.map { it.state })) return@schedule

                val request = OneTimeWorkRequestBuilder<UploadWorker>()
                    .setConstraints(networkConstraints)
                    .setInitialDelay((preferences.retryNotBefore() - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()

                // A running worker may have just observed an empty queue. Keep one successor
                // rather than KEEP-ing it and stranding a newly queued event.
                manager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
                    .result.get()
            }
        }

        fun scheduleSafetyNet(context: Context) {
            val appContext = context.applicationContext
            schedule {
                if (!AppPreferences(appContext).settings().enabled) return@schedule
                val request = PeriodicWorkRequestBuilder<UploadWorker>(1, TimeUnit.HOURS)
                    .setConstraints(networkConstraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()

                WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request,
                ).result.get()
            }
        }

        fun cancelScheduledWork(context: Context) {
            // Queue cancellation behind pending scheduling operations.
            val appContext = context.applicationContext
            schedule {
                if (AppPreferences(appContext).settings().enabled) return@schedule
                WorkManager.getInstance(appContext).apply {
                    cancelUniqueWork(UNIQUE_WORK_NAME).result.get()
                    cancelUniqueWork(PERIODIC_WORK_NAME).result.get()
                }
            }
        }

        private fun schedule(action: () -> Unit) {
            schedulingExecutor.execute {
                try {
                    action()
                } catch (_: Exception) {
                    // Events are already durable. A reconnect, boot or recovery run can retry.
                    Log.w("QrisUpload", "Unable to update upload scheduling; pending events are retained.")
                }
            }
        }
    }
}

internal fun needsUploadSuccessor(states: List<WorkInfo.State>): Boolean =
    states.none { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.BLOCKED }
