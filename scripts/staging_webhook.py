"""Local-only fixture for OptimizedUploadSmokeTest. Never forwards to a real payment endpoint."""

import hashlib
import hmac
import json
import time
from http.server import BaseHTTPRequestHandler, HTTPServer


class Webhook(BaseHTTPRequestHandler):
    attempts = {}
    pause_until = 0.0
    requests = []
    accepted = set()

    def do_GET(self):
        if self.path == "/state":
            self.respond(200, {"requests": self.requests, "accepted": len(self.accepted)})
        else:
            self.respond(404, {"status": "not_found"})

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        timestamp = self.headers.get("X-Aksa-Timestamp", "")
        signature = "sha256=" + hmac.new(
            b"staging-smoke-secret", timestamp.encode() + b"." + body, hashlib.sha256
        ).hexdigest()
        payload = None
        try:
            payload = json.loads(body)
            authorized = (
                self.path == "/api/payments/gopay-qris/notifications"
                and self.headers.get("Authorization") == "Bearer staging-smoke-token"
                and self.headers.get("X-Aksa-Device") == "staging-smoke-device"
                and hmac.compare_digest(self.headers.get("X-Aksa-Signature", ""), signature)
                and payload.get("sent_at") == int(timestamp)
                and payload.get("device_id") == "staging-smoke-device"
            )
        except (ValueError, TypeError):
            authorized = False
        if not authorized:
            self.requests.append({"amount": payload.get("amount_idr") if isinstance(payload, dict) else None, "code": 401, "time": time.time()})
            self.respond(401, {"status": "unauthorized"})
            return

        event_id = payload["event_id"]
        self.attempts[event_id] = self.attempts.get(event_id, 0) + 1
        amount = payload["amount_idr"]
        now = time.time()
        if now < Webhook.pause_until:
            # A cooldown violation must fail the device test, rather than silently pass.
            self.respond(422, {"status": "early_retry"})
        elif amount == 333_002 and self.attempts[event_id] == 1:
            Webhook.pause_until = now + 3
            self.respond(429, {"status": "paused"}, retry_after="3")
        else:
            duplicate = event_id in self.accepted
            self.accepted.add(event_id)
            self.respond(200, {"status": "paid", "event_id": event_id, "duplicate": duplicate})

    def respond(self, code, payload, retry_after=None):
        if self.path != "/state" and code != 401:
            self.requests.append({"event_id": payload.get("event_id"), "code": code, "time": time.time()})
        data = json.dumps(payload).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        if retry_after is not None:
            self.send_header("Retry-After", retry_after)
        self.end_headers()
        self.wfile.write(data)


if __name__ == "__main__":
    print("Staging fixture listening on 127.0.0.1:8087", flush=True)
    HTTPServer(("127.0.0.1", 8087), Webhook).serve_forever()
