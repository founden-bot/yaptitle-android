"""Smoke-tests the R8 release APK on an emulator: opens sample, transcribes with sherpa-onnx, exports .txt to Documents/Yapscribe."""
import re, subprocess, sys, time

A = "cc.yapcam.yapscribe"

def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout
def sh(c): return adb("shell", c)

def screen():
    for _ in range(6):
        sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml")
        x = sh("cat /sdcard/w.xml")
        if "<hierarchy" in x: return x
        time.sleep(1)
    raise SystemExit("screen could not be read")

def node(tag):
    m = re.search(r'<node [^>]*resource-id="%s"[^>]*>' % tag, screen())
    return m and m.group(0)

def wait(tag, seconds):
    began = time.time()
    while time.time() - began < seconds:
        n = node(tag)
        if n: return n
        time.sleep(1)
    x = screen()
    print("on screen:", sorted(set(re.findall(r'package="([^"]+)"', x))), [w for w in re.findall(r' text="([^"]+)"', x)][:20])
    print(adb("logcat", "-d", "-s", "AndroidRuntime:E", "DEBUG:F", "libc:F", "Yapscribe:V", "System.err:W")[-3500:])
    raise SystemExit(f"no {tag} on screen after {seconds} s")

def tap(tag, seconds=20):
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', wait(tag, seconds)).groups())
    sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")

print(adb("install", "-r", *(["--abi", sys.argv[2]] if len(sys.argv) > 2 else []), sys.argv[1]).strip())
sh(f"am start -W -n {A}/.MainActivity")
t = time.time()
tap("sample")
wait("export", 180)
print("transcribed after", round(time.time() - t), "s")
tap("export", 10)
tap("export-plain_text", 15)
wait("saved-done", 30)
tap("saved-done")
files = sh("ls -l /sdcard/Documents/Yapscribe")
print(files)
crash = adb("logcat", "-d", "-s", "AndroidRuntime:E", "Yapscribe:V")
print(crash[-2500:])
ok = ".txt" in files and "FATAL" not in crash and re.search(r"heard \d+ words", crash) is not None
print("RELEASE BUILD WORKS" if ok else "RELEASE BUILD FAILS")
sys.exit(0 if ok else 1)
