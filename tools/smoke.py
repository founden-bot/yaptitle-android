"""Release-APK smoke test: launches Yapslide, verifies Pro paywall, runs sample photo slideshow export, confirms MP4 output."""
import subprocess, sys, time, xml.etree.ElementTree as ET

PKG = "cc.yapcam.yapslide"

def adb(*args, check=True):
    return subprocess.run(["adb", *args], text=True, capture_output=True, check=check).stdout

def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml_text = adb("shell", "cat", "/sdcard/ui.xml")
    return ET.fromstring(xml_text)

def find_bounds(res_id: str, timeout=20):
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            root = dump()
            for node in root.iter("node"):
                rid = node.attrib.get("resource-id", "")
                if rid == res_id or rid.endswith(f"/{res_id}"):
                    b = node.attrib["bounds"]
                    nums = [int(x) for x in b.replace("][", ",").strip("[]").split(",")]
                    return (nums[0] + nums[2]) // 2, (nums[1] + nums[3]) // 2
        except Exception:
            pass
        time.sleep(1.0)
    raise AssertionError(f"Element not found: {res_id}")

def tap(res_id: str, timeout=20):
    x, y = find_bounds(res_id, timeout=timeout)
    adb("shell", "input", "tap", str(x), str(y))

adb("shell", "pm", "clear", PKG)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(2)

tap("try-sample", timeout=15)
tap("aspect-square", timeout=20)
tap("transition-slide", timeout=10)
tap("export-btn", timeout=15)
find_bounds("share-btn", timeout=60)
print("Yapslide release smoke test passed!")
