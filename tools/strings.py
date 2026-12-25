"""Writes Yapcrop Android strings in all 35 languages from ../crop-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Crop, rotate, and flip any video",
    "welcome_note": "Reframe vertical or widescreen videos into 9:16, 16:9, 1:1, 4:5, or 4:3 right on your iPhone. Zoom, pan, rotate 90°, flip mirrored takes, and save without watermarks.",
    "private_note": "Cropped locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "on_device_tag": "On-device",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "video_default": "Video clip",
    "back": "Back",
    "original_label": "Original",
    "source_label": "Source",
    "output_label": "Output",
    "ready_label": "Ready",
    "zoom_label": "Zoom",
    "crop_ratio": "Crop ratio",
    "rotate_flip": "Rotate & flip",
    "reset_action": "Reset",
    "rotate_90": "Rotate 90°",
    "flip_h": "Flip H",
    "flip_v": "Flip V",
    "mute_audio": "Mute",
    "zoom_position": "Zoom & position",
    "horizontal_label": "Horizontal",
    "vertical_label": "Vertical",
    "export_action": "Export",
    "save": "Save",
    "cropping_video": "Cropping video...",
    "compare_original": "Compare original",
    "showing_original": "Showing original",
    "free_used_note": "That was this week's free one.",
    "export_failed_title": "Could not export video",
    "export_failed": "Could not export the cropped video.",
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
    "week_used": "This week's free crop is used. With %@, crop and rotate as many videos as you like.",
    "free_note": "Free: one cropped video a week. %@ has no limit.",
    "pro_title": "Crop and rotate every video",
    "today_note": "Crop, zoom, rotate, and flip unlimited videos in full quality with zero watermarks and nothing to pay now.",
    "f1": "Unlimited video crops",
    "f1_note": "No weekly limit, for videos of any length or resolution.",
    "f2": "9:16, 16:9, 1:1, 4:5 & 4:3 presets",
    "f2_note": "Reframe vertical or widescreen footage with zoom and pan precision.",
    "f4": "Rotate 90° and mirror flip",
    "f4_note": "Fix sideways clips or flip mirrored front-camera takes in one tap.",
    "f3_note": "Cropped locally on your iPhone. Nothing is uploaded, and no account is needed.",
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

def xml(text: str) -> str:
    return (
        text.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace('"', '\\"')
        .replace("\n", "\\n")
    )

def clean_ios_terms(text: str) -> str:
    for a, b in IOS_TERM_SWAPS:
        text = text.replace(a, b)
    return text

def main():
    cap_dir = HERE / "../captions-android/strings"
    cap_app = json.loads((cap_dir / "app.json").read_text())
    cap_en = {**cap_app.get("en", {}), **json.loads((cap_dir / "new.en.json").read_text())}
    ios_dir = HERE / "../crop-ios/Localization"
    langs = sorted(p.stem.split(".", 1)[1] for p in ios_dir.glob("strings.*.json"))
    for lang in langs:
        ios = json.loads((ios_dir / f"strings.{lang}.json").read_text())["app"]
        cap_new_file = cap_dir / f"new.{lang}.json"
        cap_new = json.loads(cap_new_file.read_text()) if cap_new_file.exists() else {}
        cap = {**cap_app.get(lang, {}), **cap_new}

        out = {}
        for k, ios_key in SHARED.items():
            if lang == "en":
                val = ios_key
            else:
                val = ios.get(ios_key) or cap.get(k) or ios_key
            val = clean_ios_terms(val)
            out[k] = numbered(val)

        for k in SISTER:
            val = cap.get(k) or cap_en.get(k) or ""
            out[k] = numbered(val)

        suffix = FOLDER.get(lang, lang)
        folder = RES / (f"values-{suffix}" if suffix else "values")
        folder.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Yapcrop</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapcrop Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
