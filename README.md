# Aksa QRIS Listener

Android notification bridge for a merchant-owned device. The app observes notifications from one explicitly configured package, extracts an IDR amount from successful-payment text, queues the event locally, and sends a signed HTTPS webhook.

## Safety defaults

- Forwarding is disabled initially.
- An exact source package must be configured.
- Unknown, pending, failed, and amount-less notifications are never forwarded.
- Events are deduplicated and uploaded serially with WorkManager.
- URL, Bearer token, HMAC secret, queue, and observed events are stored with AES-256 EncryptedSharedPreferences.
- Transient failures are retried with a connected-network constraint and exponential backoff; a 15-minute safety-net worker drains anything left behind.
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

The server rejects invalid signatures and malformed envelopes. It returns `200` for matched/duplicate events and `202` after safely recording an authenticated unmatched or stale event. The listener only removes an event after a 2xx response; permanent 4xx events remain locally available for review without blocking the queue.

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
