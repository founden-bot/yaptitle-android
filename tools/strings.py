"""Writes Yapframe Android strings in all 35 languages from ../frame-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).resolve().parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Save sharp photos from any video",
    "welcome_note": "Scrub frame by frame, auto-find the sharpest non-blurry stills, crop for thumbnails, and export full-resolution JPEG, PNG, or HEIC photos right on your iPhone.",
    "still_tag": "4K Still",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "video_default": "Video clip",
    "back": "Back",
    "extract_action": "Extract",
    "save": "Save",
    "frame_number_fmt": "Frame %lld",
    "resolution_label": "Resolution",
    "timestamp_label": "Timestamp",
    "format_label": "Format",
    "crop_label": "Crop",
    "original_label": "Original",
    "frame_scrubber": "Frame scrubber",
    "step_back_1f": "-1 frame",
    "step_fwd_1f": "+1 frame",
    "sharpest_frames": "Sharpest frames",
    "find_sharpest": "Find sharpest",
    "scanning": "Scanning",
    "photo_ready": "Photo ready",
    "extracting_photo": "Extracting full-quality photo",
    "export_failed_title": "Could not extract photo",
    "export_failed": "Could not encode the photo.",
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
    "week_used": "This week's free video is used. With %@, extract photos from as many videos as you like.",
    "free_note": "Free: one video a week. %@ has no limit.",
    "pro_title": "Grab crisp photos from any video",
    "today_note": "Extract full-resolution 4K frames, find the sharpest moments automatically, and export lossless PNG, JPEG, or HEIC stills with nothing to pay now.",
    "f1": "Unlimited photo extractions",
    "f1_note": "No weekly limit, for 4K or HD videos of any length.",
    "f2": "Auto-find sharpest frames",
    "f2_note": "Scan any clip locally to pick crisp, blur-free stills and thumbnails in one tap.",
    "f4": "Frame-exact stepping & crops",
    "f4_note": "Step one frame at a time and export Original, 16:9, 9:16, 4:5, or 1:1 in JPEG, PNG, or HEIC.",
    "f3_note": "Extracted locally on your iPhone. Nothing is uploaded, and no account is needed.",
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
    ("HEIC", "WEBP"),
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
ios_dir = HERE.parent / "frame-ios/Localization"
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
        val = (cap.get(k) or cap_en.get(k) or "").replace("Yaptitle", "Yapframe")
        out[k] = numbered(swap_ios(val))

    suffix = FOLDER.get(lang, lang)
    folder = RES / (f"values-{suffix}" if suffix else "values")
    folder.mkdir(parents=True, exist_ok=True)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    if lang == "en":
        lines.append('    <string name="app_name" translatable="false">Yapframe</string>')
        lines.append('    <string name="pro_name" translatable="false">Yapframe Pro</string>')
    for k in sorted(out):
        lines.append(f'    <string name="{k}">{xml_escape(out[k])}</string>')
    lines.append("</resources>")
    (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")

print(f"Wrote strings.xml for {len(langs)} languages.")
