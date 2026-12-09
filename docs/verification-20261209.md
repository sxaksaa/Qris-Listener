# Version 0.5.0 verification — 9 December 2026

## Software checks

- 57 debug/release unit tests passed, including queue retention, credential-revision races, explicit resume, Retry-After, cancellation, concurrent drains and status presentation.
- Signed `next` APK built with R8 and resource shrinking. Signature matches the previously installed `next` app, enabling an in-place update with configuration retained.
- Lint: 0 errors, 21 nonfatal dependency/icon/resource warnings.
- The production manifest contains no staging control receiver. Staging uses a separate application ID, fixed dummy credentials and a loopback-only endpoint.

## A56 device checks

Verified on the connected Samsung A56 using the isolated optimized staging app:

- Real Android notification callback → parser → encrypted queue → signed local webhook.
- Delivery after removing the staging app's recent task.
- Delivery while the screen is off.
- Queue retention when the staging USB loopback endpoint is disconnected, followed by automatic upload after restoring it.
- A single authentication rejection pauses further requests; three notifications stay queued and appear in the persistent notification. Saving corrected configuration resumes all three.
- The pending queue and foreground service recover after terminating the staging process.
- After an actual phone reboot and the owner's first unlock, the production listener and foreground service start without opening the app. The staging queue retained before reboot is uploaded automatically once its loopback mapping is restored.
- Persistent notification shows listener status, queue/issue counts and the last server acknowledgement. Normal dashboard layout was visually inspected. An additional paused-state visual script required an unlocked device; it stopped at the lockscreen, and its dummy staging configuration was restored through the control receiver.

No Wi-Fi/mobile-data settings were changed. The offline check disconnects only the staging endpoint. No battery-percentage improvement is claimed from these short functional tests.

## Real payment

An owner-authorized real QRIS invoice for Rp501 was verified after the update. A read-only production check confirmed the order became `paid`, with one matching notification event and one issued license. The notification originated from the configured GoPay Merchant package and device. Private order identifiers and transaction details are excluded from this public report. No synthetic requests were sent to production.

The original version remains disabled with its data retained. The newly signed app continues to use the existing merchant configuration, and its signing files are privately backed up outside Git.
