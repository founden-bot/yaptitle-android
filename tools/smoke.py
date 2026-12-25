"""The release build, as people get it, on a running phone: it opens its sample, films, and saves what it filmed. python3 tools/smoke.py <signed apk>"""
import re, subprocess, sys, time
A = "cc.yapcam.yaptwin"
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
def wait(tag, seconds=20):
    began = time.time()
    while time.time() - began < seconds:
        n = node(tag)
        if n: return n
        time.sleep(1)
    x = screen(); print("on screen:", sorted(set(re.findall(r'package="([^"]+)"', x))), [w for w in re.findall(r' (?:text|content-desc|resource-id)="([^"]+)"', x)][:40]); print(adb("logcat", "-d", "-s", "AndroidRuntime:E", "Yaptwin:V")[-2500:])
    raise SystemExit(f"no {tag} on screen after {seconds} s")
def tap(tag, seconds=20):
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', wait(tag, seconds)).groups()); sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
def saved(): return len(re.findall(r"\.mp4", sh("ls /sdcard/Movies/Yaptwin")))
print(adb("install", "-r", "-g", sys.argv[1]).strip())
sh(f"am start -W -n {A}/.MainActivity"); wait("shutter", 40)
tap("takes"); tap("sample"); wait("save", 40); time.sleep(3)
t = time.time(); tap("save"); wait("saved", 240); print("sample saved after", round(time.time() - t), "s"); tap("saved-done"); ok = saved() == 1
tap("editor-close"); time.sleep(2)
if not node("shutter"): sh("input keyevent BACK")
wait("shutter"); time.sleep(6)
# While it films the picture never rests, so the screen is not read: the same place is touched again.
def shutter(seconds): tap("shutter"); time.sleep(seconds); x1, y1, x2, y2 = at; sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
at = tuple(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', wait("shutter")).groups()))
shutter(5); time.sleep(6)
if not node("save"): print("one side after the other"); shutter(9); time.sleep(4)
t = time.time(); tap("save", 40); wait("saved", 240); print("film saved after", round(time.time() - t), "s"); ok &= saved() == 2
print(sh("ls -l /sdcard/Movies/Yaptwin")); crash = adb("logcat", "-d", "-s", "AndroidRuntime:E", "Yaptwin:V"); print(crash[-2500:]); ok &= "FATAL" not in crash
print("RELEASE BUILD WORKS" if ok else "RELEASE BUILD FAILS"); sys.exit(0 if ok else 1)
