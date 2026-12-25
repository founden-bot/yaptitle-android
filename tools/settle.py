"""Presses "Wait" on the phone's own "System UI isn't responding" until it stays away: python3 tools/settle.py. A crash of the app still fails its test."""
import re, subprocess, time
def sh(c): return subprocess.run(["adb", "shell", c], capture_output=True, text=True).stdout
quiet, began = 0, time.time()
while quiet < 3 and time.time() - began < 90:
    x = sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml >/dev/null 2>&1; cat /sdcard/w.xml")
    m = re.search(r'resource-id="android:id/aerr_wait"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
    if m: a, b, c, d = map(int, m.groups()); sh(f"input tap {(a + c) // 2} {(b + d) // 2}"); quiet = 0; print("pressed Wait")
    elif "<hierarchy" in x: quiet += 1
    time.sleep(3)
print("settled after", round(time.time() - began), "s")
