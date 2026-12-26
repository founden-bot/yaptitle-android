"""Writes Yapgif Android strings in all 35 languages from ../gif-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).resolve().parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Turn any video into a GIF",
    "welcome_note": "Convert clips into smooth looping, bounce, or reverse GIFs right on your iPhone. Pick your trim range, frame rate, speed, and HD size without watermarks.",
    "private_note": "Encoded locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "on_device_tag": "On-device",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "video_default": "Video clip",
    "back": "Back",
    "size_label": "Size",
    "frames_label": "Frames",
    "speed_label": "Speed",
    "clip_range": "Clip range",
    "start_label": "Start",
    "end_label": "End",
    "loop_speed": "Loop & speed",
    "fps_size": "Frame rate & size",
    "loop_label": "Loop",
    "bounce_label": "Bounce",
    "reverse_label": "Reverse",
    "make_gif": "Make GIF",
    "save": "Save",
    "making_gif": "Making GIF...",
    "free_used_note": "That was this week's free one.",
    "export_failed_title": "Could not export GIF",
    "export_failed": "Could not export the GIF file.",
    "unreadable": "This video could not be loaded.",
    "delete": "Delete",
    "cancel": "Cancel",
    "share": "Share",
    "done": "Done",
    "close": "Close",
    "more": "More",
    "ok": "OK",
    "help": "Support",
    "privacy": "Privacy policy",
    "terms": "Terms of Use",
    "manage": "Manage subscription",
    "try_again": "Try again",
    "week_used": "This week's free GIF is used. With %@, make as many GIFs as you like.",
    "free_note": "Free: one saved GIF a week. %@ has no limit.",
    "pro_title": "Turn every video into a GIF",
    "today_note": "Convert unlimited videos into crisp looping, bounce, and reverse GIFs in HD with zero watermarks and nothing to pay now.",
    "f1": "Unlimited GIF exports",
    "f1_note": "No weekly limit, for clips of any length or resolution.",
    "f2": "Loop, bounce & reverse",
    "f2_note": "Create smooth infinite loops, Boomerang bounces, or reversed reaction GIFs.",
    "f4": "FPS, speed & HD size control",
    "f4_note": "Dial in 10 to 20 FPS, 0.5x to 2x playback speed, and 360p, 480p, or 720p HD.",
    "f3_note": "Encoded locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "yearly": "Yearly",
    "monthly": "Monthly",
    "lifetime": "Lifetime",
    "per_year": "%@ / year",
    "per_month": "%@ / month",
    "once": "%@ once",
    "free_then": "Free for %@, then %@",
    "month_billed_yearly": "%@ a month, billed yearly",
    "any_time": "Cancel any time",
    "for_good": "Pay once, yours for good",
    "start_trial": "Start free trial",
    "buy_for": "Buy for %@",
    "subscribe_for": "Subscribe for %@",
    "go_on": "Continue",
    "best": "Best value",
    "today": "Today",
    "in_time": "In %@",
    "restore": "Restore purchases",
    "pro_on": "%@ is on.",
    "pending": "Your purchase is waiting for approval. %@ turns on as soon as it is approved.",
    "thanks": "Thank you for supporting %@.",
}

SISTER = ["f3", "saved", "trial_then", "renews", "unreachable", "nothing_found", "no_room", "play", "pause", "delete_ask", "delete_note"]

IOS_TERM_SWAPS = [
    ("your iPhone", "your phone"),
    ("on iPhone", "on your phone"),
    ("deinem iPhone", "deinem Handy"),
    ("tu iPhone", "tu teléfono"),
    ("votre iPhone", "votre téléphone"),
    ("sul tuo iPhone", "sul tuo telefono"),
    ("je iPhone", "je telefoon"),
    ("seu iPhone", "seu celular"),
    ("iPhonu", "Androidu"),
    ("iPhonie", "Androidzie"),
    ("iPhone-odon", "telefonodon"),
    ("iPhonellasi", "puhelimellasi"),
    ("iPhonen din", "mobilen din"),
    ("iPhone", "Android"),
]

FOLDER = {
    "en": "", "id": "in", "he": "iw", "pt-BR": "pt",
    "pt-PT": "pt-rPT", "zh-Hans": "zh-rCN", "zh-Hant": "zh-rTW", "es-419": "b+es+419",
}

def numbered(text: str) -> str:
    if re.search(r"%\d\$(@|lld)", text):
        text = re.sub(r"%(\d)\$@", r"%\1$s", text)
        text = re.sub(r"%(\d)\$lld", r"%\1$d", text)
        return text
    n = iter(range(1, 9))
    return re.sub(r"%(@|lld)", lambda m: f"%{next(n)}${'s' if m[1] == '@' else 'd'}", text)

def xml_escape(text: str) -> str:
    return (
        text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace('"', '\\"')
        .replace("\n", "\\n")
    )

def swap_ios(text: str) -> str:
    for a, b in IOS_TERM_SWAPS:
        text = text.replace(a, b)
    return text

cap_dir = HERE.parent / "captions-android/strings"
cap_app = json.loads((cap_dir / "app.json").read_text())
cap_en = {**cap_app.get("en", {}), **json.loads((cap_dir / "new.en.json").read_text())}
ios_dir = HERE.parent / "gif-ios/Localization"
langs = sorted(p.stem.split(".", 1)[1] for p in ios_dir.glob("strings.*.json"))
for lang in langs:
    ios = json.loads((ios_dir / f"strings.{lang}.json").read_text())["app"]
    cap_new_file = cap_dir / f"new.{lang}.json"
    cap_new = json.loads(cap_new_file.read_text()) if cap_new_file.exists() else {}
    cap = {**cap_app.get(lang, {}), **cap_new}

    out = {}
    for k, ios_key in SHARED.items():
        val = ios_key if lang == "en" else (ios.get(ios_key) or cap.get(k) or ios_key)
        out[k] = numbered(swap_ios(val))
    for k in SISTER:
        val = (cap.get(k) or cap_en.get(k) or "").replace("Yaptitle", "Yapgif")
        out[k] = numbered(swap_ios(val))

    suffix = FOLDER.get(lang, lang)
    folder = RES / (f"values-{suffix}" if suffix else "values")
    folder.mkdir(parents=True, exist_ok=True)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    if lang == "en":
        lines.append('    <string name="app_name" translatable="false">Yapgif</string>')
        lines.append('    <string name="pro_name" translatable="false">Yapgif Pro</string>')
    for k in sorted(out):
        lines.append(f'    <string name="{k}">{xml_escape(out[k])}</string>')
    lines.append("</resources>")
    (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")

print(f"Wrote strings.xml for {len(langs)} languages.")
