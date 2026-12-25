"""The release build, as people get it, on a running phone: it opens, writes the captions of its sample, hears a video itself, and saves it. python3 tools/smoke.py <signed apk> [processor kind]"""
import re, subprocess, sys, time
A = "cc.yapcam.yaptitle"
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout
def sh(c): return adb("shell", c)
def screen():
    for _ in range(6):
        sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml"); x = sh("cat /sdcard/w.xml")
        if "<hierarchy" in x: return x
        time.sleep(1)
    raise SystemExit("the screen could not be read")
def node(tag):
    m = re.search(r'<node [^>]*resource-id="%s"[^>]*>' % tag, screen())
    return m and m.group(0)
def wait(tag, seconds):
    began = time.time()
    while time.time() - began < seconds:
        n = node(tag)
        if n: return n
        time.sleep(1)
    x = screen(); print("on screen:", sorted(set(re.findall(r'package="([^"]+)"', x))), [w for w in re.findall(r' text="([^"]+)"', x)][:20]); print(adb("logcat", "-d", "-s", "AndroidRuntime:E", "Yaptitle:V")[-2500:])
    raise SystemExit(f"no {tag} on screen after {seconds} s")
def tap(tag, seconds=20):
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', wait(tag, seconds)).groups()); sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
print(adb("install", "-r", *(["--abi", sys.argv[2]] if len(sys.argv) > 2 else []), sys.argv[1]).strip())
sh(f"am start -W -n {A}/.MainActivity")
tap("sample"); wait("save", 40); time.sleep(4)
# Paused, or the screen never comes to rest long enough to be read.
tap("play"); tap("save", 40); t = time.time(); wait("saved", 240); print("sample saved after", round(time.time() - t), "s"); tap("saved-done")
files = sh("ls -l /sdcard/Movies/Yaptitle"); print(files); ok = ".mp4" in files
# The saved video, heard by the app itself: its own words are written again.
tap("tab-TEXT"); wait("lines", 20)
for _ in range(6):
    if node("spoken"): break
    sh("input swipe 270 1000 270 300 300"); time.sleep(1)
tap("spoken"); time.sleep(1)
tap("language-de"); t = time.time(); wait("save", 240); print("heard again after", round(time.time() - t), "s")
crash = adb("logcat", "-d", "-s", "AndroidRuntime:E", "Yaptitle:V"); print(crash[-2500:]); ok &= "FATAL" not in crash and re.search(r"heard .* words", crash) is not None
print("RELEASE BUILD WORKS" if ok else "RELEASE BUILD FAILS"); sys.exit(0 if ok else 1)
