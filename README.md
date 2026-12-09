# Aksa QRIS Listener

Android notification bridge for a merchant-owned device. The app observes notifications from one explicitly configured package, extracts an IDR amount from successful-payment text, queues the event locally, and sends a signed HTTPS webhook.

## Safety defaults

- Forwarding is disabled initially.
- An exact source package must be configured.
- Unknown, pending, failed, and amount-less notifications are never forwarded.
- Events are deduplicated and uploaded serially with WorkManager.
- URL, Bearer token, HMAC secret, queue, and observed events are stored with AES-256 EncryptedSharedPreferences.
- Transient failures are retried with a connected-network constraint and exponential backoff; an hourly safety-net worker drains anything left behind.
- A low-priority `specialUse` foreground service keeps a visible guard notification while forwarding is enabled.
- Webhooks require an independent Bearer token and are also signed with HMAC-SHA256.
- Cleartext HTTP is disabled.

## Webhook contract

Headers:

```text
Authorization: Bearer <independent webhook token>
X-Aksa-Device: <device id>
X-Aksa-Timestamp: <unix milliseconds>
X-Aksa-Signature: sha256=<hex hmac>
```

Signature input:

```text
HMAC_SHA256(secret, timestamp + "." + exact_raw_request_body)
```

Server environment (use two different random values):

```dotenv
GOPAY_QRIS_WEBHOOK_TOKEN=<copy to the app's Bearer webhook token field>
GOPAY_QRIS_WEBHOOK_SECRET=<copy to the app's HMAC signing secret field>
```

The server rejects invalid signatures and malformed envelopes. It returns `200` for matched/duplicate events and `202` after safely recording an authenticated unmatched or stale event. The listener only removes an event after a 2xx response. HTTP `401`, `403` and `404` pause uploads while retaining every pending event. Correct the configuration (including the phone clock for `401`) and use **Save & retry uploads** to resume. Other permanent errors such as `422` move only the rejected event to encrypted Device issues so subsequent payments can continue.

## Battery and upload behavior

- Notification callbacks are filtered by the exact merchant package before parsing or hashing. Other apps' notification contents are not processed.
- Payments are queued durably and scheduled on arrival. They do not wait for the hourly safety net. WorkManager may defer execution under Android power-management rules.
- Scheduling keeps at most one pending successor behind the running upload. New events do not reset the backoff of a worker waiting for connectivity or retry.
- Immediate and periodic drains share a mutex. The live queue is drained serially, including notifications arriving during an upload, with a two-minute budget per drain before yielding to retry.
- The HTTP client and connection pool are reused. Cancellation cancels the HTTP call and retains the queued event for recovery.
- Retryable responses with `Retry-After` pause uploads until the requested delay or RFC 1123 date. The deadline is stored encrypted and applies to new notifications and recovery workers too. A delayed WorkManager successor resumes uploads without keeping the process awake. Invalid, expired or missing headers use the existing exponential backoff; unreasonable waits are bounded to 24 hours.
- The last 256 acknowledged event IDs are retained in encrypted storage to avoid uploading the same active notification again after reconnecting. Backend idempotency remains required.
- Configuration readiness is shown separately from the last server acknowledgement. A `202` status such as `unmatched`, `ambiguous` or `stale` points the operator to the website admin for reconciliation.
- The dashboard and persistent notification distinguish actual listener connection from notification permission. Both show queue/error counts, the last server acknowledgement and upload pauses. Updates are event-driven, coalesced over 150 ms and posted only when the status changes; there is no polling loop.
- A configuration pause survives process and phone restarts. Notifications continue to be queued without additional rejected requests. An explicit configuration save clears the pause, and a revision check prevents an old in-flight rejection from pausing newly saved credentials.
- The guard service remains enabled; this release does not add polling, continuous heartbeats, charging-only constraints, or Wi-Fi-only restrictions.

The hourly safety net replaces the previous 15-minute interval to reduce idle scheduling. Only the fallback recovery interval changes; normal notification-triggered uploads and exponential retries keep their existing timing. A rare event left without an immediate job can therefore take longer to recover. Battery savings and delivery latency must be measured on the actual merchant phone, with the screen off and during connectivity loss; no percentage improvement is claimed.

Release APKs enable R8 code optimization and resource shrinking. The persisted worker class name and its public constructor are explicitly retained so WorkManager jobs survive app updates. Keep each release's `app/build/outputs/mapping/release/mapping.txt` for interpreting crash reports.

## Build and verify

Use JDK 17 and Android SDK platform 35. Set `ANDROID_HOME` or an ignored `local.properties` file.

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
```

Debug builds use the separate `.staging` application ID and only the USB loopback endpoint. Tests use synthetic notifications and a local mock server; they never contact production.

`optimizedStaging` inherits the release optimizer but uses `.optimized.staging`, the debug signing key, and the same loopback-only endpoint. Instrumentation targets this variant to verify the optimized worker, real encrypted preferences and delayed scheduling. To run its smoke test on a connected disposable emulator:

```powershell
.\gradlew.bat :app:assembleOptimizedStaging :app:assembleOptimizedStagingAndroidTest
python scripts/staging_webhook.py
# In a second terminal:
adb reverse tcp:8087 tcp:8087
adb install -r app/build/outputs/apk/optimizedStaging/app-optimizedStaging.apk
adb install -r app/build/outputs/apk/androidTest/optimizedStaging/app-optimizedStaging-androidTest.apk
adb shell am instrument -w -e class com.aksaxiterz.qrislistener.OptimizedUploadSmokeTest com.aksaxiterz.qrislistener.optimized.staging.test/androidx.test.runner.AndroidJUnitRunner
```

The smoke test disables forwarding when finished. Stop the local fixture and remove the temporary `adb reverse` mapping after the test. Staging builds are for synthetic local tests and cannot update the production merchant app.

The optimized staging source set also contains `test.StagingControlReceiver` for device lifecycle checks. Its fixed dummy credentials, `com.android.shell` source and loopback endpoint cannot reach production. Explicit shell broadcasts can set up the fixture, read redacted queue/notification state, simulate a bad token and restore it, remove only the test app's task, restart only its process, or stop it. This receiver is absent from production APKs. Disconnecting the staging USB reverse mapping simulates an unreachable endpoint without changing the merchant phone's Wi-Fi/mobile data.

`scripts/device_lifecycle_check.py` requires an explicit ADB serial and checks notification capture, task removal, screen-off delivery, disconnected-endpoint recovery, configuration pause/resume, process restart and phone-boot recovery. Run the phone reboot/unlock step explicitly between `prepare-boot` and `verify-boot`. `scripts/staging_ui_check.py` additionally exercises the paused dashboard and Save & retry action; unlock the disposable test device first. The scripts never enter device credentials.

Without `keystore.properties`, `assembleRelease` produces an **unsigned** APK. To update the existing merchant installation, restore the original release keystore and its ignored properties file before building. Do not replace the signing key or uninstall the merchant app to work around signing errors; uninstalling removes its local configuration and pending events.

When the original signing key is unavailable, `next` builds a separately installed production app (`com.aksaxiterz.qrislistener.next`, labeled **Aksa QRIS Listener Baru**) using the ignored `next-keystore.properties` and `aksa-qris-next.jks`. Copy the existing configuration locally, grant notification access to the new app, and disable the old forwarder after its pending queue is empty. Retain the old app and any Review events for reconciliation. Back up the new signing files privately so future updates can replace the `next` app directly. Never commit signing files or migration credentials.

## First calibration

1. Install the signed release APK on the dedicated merchant phone.
2. Grant notification access.
3. Keep forwarding disabled.
4. Set the exact GoPay Merchant package name (it can be copied from the last observed event during calibration).
5. Make a small real transaction and inspect the title/text/classification shown in the app.
6. Update parser phrases only after confirming the genuine notification format.
7. Configure the same independent Bearer token on the server and in the app.
8. Configure a different HMAC signing secret on the server and in the app, then enable forwarding.
9. Allow the persistent status notification and exempt the app from aggressive battery optimization.

Do not use customer screenshots as automatic proof of payment. The server remains responsible for final matching and fulfillment.

## Operational limits

- Dedicate this merchant/outlet to website payments. The notification contains merchant, amount, and time, but no provider transaction ID that the listener can verify.
- Keep notification access enabled and exempt the listener from battery sleeping rules. A foreground service improves survival but cannot override every manufacturer-specific task killer.
- `specialUse` is appropriate for this private merchant APK. Publishing through Google Play requires declaring and passing review for this foreground-service use case.
- Back up `aksa-qris-release.jks` together with `keystore.properties`. Both are ignored by Git and are required to install future updates without uninstalling the app.
- Keep forwarding disabled until the production endpoint, database migration, and a small real-payment test have all passed.
