"""Verify the actual paused-state UI and Save & retry action with dummy staging credentials."""
import argparse
import atexit
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET

p = argparse.ArgumentParser()
p.add_argument("--adb", required=True)
p.add_argument("--serial", required=True)
p.add_argument("--screenshot", required=True)
a = p.parse_args()
package = "com.aksaxiterz.qrislistener.optimized.staging"

def adb(*args):
    return subprocess.run([a.adb,"-s",a.serial,*args],check=True,capture_output=True).stdout

def control(command="state"):
    output=adb("shell","am broadcast --receiver-foreground -n "+package+"/com.aksaxiterz.qrislistener.test.StagingControlReceiver --es command "+command).decode()
    return json.loads(re.search(r'data="(.*)"',output).group(1))

def ui():
    adb("shell","uiautomator dump /data/local/tmp/qris-staging-ui.xml")
    root=ET.fromstring(adb("exec-out","cat","/data/local/tmp/qris-staging-ui.xml"))
    if not any(n.attrib.get("package")==package for n in root.iter("node")):
        raise RuntimeError("Unlock the test device before visual UI checks; no device PIN entry is automated.")
    return root

def tap(node):
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.attrib["bounds"]))
    adb("shell",f"input tap {(x1+x2)//2} {(y1+y2)//2}")

def find(predicate):
    for _ in range(6):
        root=ui()
        node=next((n for n in root.iter("node") if predicate(n)),None)
        if node is not None: return root,node
        scroll=next(n for n in root.iter("node") if n.attrib.get("scrollable")=="true")
        x1,y1,x2,y2=map(int,re.findall(r"\d+",scroll.attrib["bounds"]))
        adb("shell",f"input swipe {(x1+x2)//2} {y2-180} {(x1+x2)//2} {y1+180} 400")
    raise AssertionError("Control not found")

def button(text):
    root,node=find(lambda n:n.attrib.get("text")==text)
    parents={c:p for p in root.iter() for c in p}
    while node.attrib.get("clickable")!="true": node=parents[node]
    tap(node)

# Check the visual test precondition before changing any test credentials.
adb("shell","am start -n "+package+"/com.aksaxiterz.qrislistener.MainActivity")
ui()
def restore_test_configuration():
    try:
        control("resume")
    except (subprocess.SubprocessError, ValueError, AttributeError):
        pass
atexit.register(restore_test_configuration)
control("bad-token")
adb("shell","cmd notification post -t 'Pembayaran QRIS statis diterima' qris-ui-auth 'Rp 333061 di Aksa Xiterz.'")
for _ in range(40):
    if control().get("blocked")==401: break
    time.sleep(0.25)
assert control().get("blocked")==401
adb("shell","am start -n "+package+"/com.aksaxiterz.qrislistener.MainActivity")
root=ui()
assert any(n.attrib.get("text")=="PAUSED" for n in root.iter("node"))
adb("shell","screencap -p /data/local/tmp/qris-paused.png")
adb("pull","/data/local/tmp/qris-paused.png",a.screenshot)
button("Review secure configuration")
_,field=find(lambda n:n.attrib.get("class")=="android.widget.EditText" and any(c.attrib.get("text")=="Bearer webhook token" for c in n.iter("node")))
tap(field)
adb("shell","input keycombination 113 29")
adb("shell","input keyevent 67")
adb("shell","input text staging-smoke-token")
adb("shell","input keyevent 4")
button("Save & retry uploads")
for _ in range(50):
    state=control()
    if state.get("blocked") is None and state["queued"]==0 and state.get("last_code")==200: break
    time.sleep(0.25)
assert state.get("blocked") is None and state["queued"]==0 and state.get("last_code")==200
adb("shell","rm /data/local/tmp/qris-paused.png /data/local/tmp/qris-staging-ui.xml")
print(json.dumps({"pausedUiVisible":True,"saveAndRetryRecoveredQueue":True,"state":state}),flush=True)
