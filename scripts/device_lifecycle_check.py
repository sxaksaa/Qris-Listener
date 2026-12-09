"""Exercise only the loopback staging app on an explicitly selected Android device."""

import argparse
import json
import re
import shlex
import subprocess
import time
import urllib.request

PACKAGE = "com.aksaxiterz.qrislistener.optimized.staging"
RECEIVER = PACKAGE + "/com.aksaxiterz.qrislistener.test.StagingControlReceiver"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--phase", required=True, choices=("baseline", "offline", "auth", "process", "prepare-boot", "verify-boot", "state"))
    args = parser.parse_args()

    def adb(*command):
        return subprocess.run([args.adb, "-s", args.serial, *command], check=True, capture_output=True, text=True, encoding="utf-8", timeout=20).stdout

    def control(command="state"):
        output = adb("shell", "am", "broadcast", "--receiver-foreground", "-n", RECEIVER, "--es", "command", command)
        match = re.search(r'data="(.*)"', output)
        if not match:
            raise RuntimeError("Missing staging control response: " + output)
        return json.loads(match.group(1))

    def server():
        with urllib.request.urlopen("http://127.0.0.1:8087/state", timeout=3) as response:
            return json.load(response)

    def wait_for(label, predicate, timeout=70):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            value = predicate()
            if value:
                return value
            time.sleep(0.5)
        raise AssertionError("Timed out: " + label)

    def post(amount):
        title = shlex.quote("Pembayaran QRIS statis diterima")
        text = shlex.quote(f"Rp {amount} di Aksa Xiterz.")
        adb("shell", f"cmd notification post -t {title} qris-lifecycle-{amount} {text}")

    def remove_bridge():
        adb("reverse", "--remove", "tcp:8087")

    def restore_bridge():
        adb("reverse", "tcp:8087", "tcp:8087")

    phase = args.phase
    before = server()
    if phase == "baseline":
        state = control("setup")
        wait_for("listener connection", lambda: control().get("connected"))
        post(333_011)
        wait_for("notification upload", lambda: server()["accepted"] == before["accepted"] + 1)
        control("remove-task")
        post(333_012)
        wait_for("upload after task removal", lambda: server()["accepted"] == before["accepted"] + 2)
        try:
            adb("shell", "input", "keyevent", "223")  # KEYCODE_SLEEP
            post(333_013)
            wait_for("screen-off upload", lambda: server()["accepted"] == before["accepted"] + 3)
        finally:
            adb("shell", "input", "keyevent", "224")  # Restore display; never enter a PIN.
        state = wait_for("idle status notification", lambda: (s if (s := control())["queued"] == 0 and s["connected"] and "0 queued" in s.get("notification_text", "") else None))
    elif phase in ("offline", "process", "prepare-boot"):
        remove_bridge()
        try:
            post({"offline": 333_021, "process": 333_041, "prepare-boot": 333_051}[phase])
            state = wait_for("durable offline event", lambda: (s if (s := control())["queued"] > 0 and any(s["attempts"]) else None))
            if phase == "prepare-boot":
                # Keep the bridge disconnected until the external reboot/unlock step completes.
                print(json.dumps({"phase": phase, "state": state, "accepted_before": before["accepted"]}), flush=True)
                return
            if phase == "process":
                old_pid = adb("shell", "pidof", PACKAGE).strip()
                control("restart-process")
                time.sleep(1)
                def new_process():
                    try:
                        pid = adb("shell", "pidof", PACKAGE).strip()
                        return pid if pid and pid != old_pid else None
                    except subprocess.CalledProcessError:
                        return None
                wait_for("automatic process restart", new_process, timeout=30)
                state = control()
                assert state["enabled"] and state["queued"] > 0
        finally:
            if phase != "prepare-boot": restore_bridge()
        wait_for("recovery upload", lambda: server()["accepted"] == before["accepted"] + 1)
        state = control()
        assert state["queued"] == 0 and state["failed"] == 0
    elif phase == "auth":
        control("bad-token")
        post(333_031)
        wait_for("configuration pause", lambda: control().get("blocked") == 401)
        rejected_count = len(server()["requests"])
        post(333_032)
        post(333_033)
        state = wait_for("three queued payments", lambda: (s if (s := control())["queued"] == 3 else None))
        time.sleep(1)
        state = control()
        assert len(server()["requests"]) == rejected_count, "Rejected requests continued during pause"
        assert "401" in state.get("notification_title", "")
        assert "3 queued" in state.get("notification_text", "")
        control("resume")
        wait_for("configuration recovery", lambda: server()["accepted"] == before["accepted"] + 3)
        state = control()
        assert state["queued"] == 0 and state.get("blocked") is None
    elif phase == "verify-boot":
        restore_bridge()
        wait_for("boot recovery", lambda: server()["accepted"] == before["accepted"] + 1)
        state = control()
        assert state["enabled"] and state["connected"] and state["queued"] == 0
    else:
        state = control()
    print(json.dumps({"phase": phase, "state": state, "accepted": server()["accepted"]}), flush=True)


if __name__ == "__main__":
    main()
