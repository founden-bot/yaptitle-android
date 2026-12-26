"""Writes Yapmark Android strings in all 35 languages from ../mark-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).resolve().parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Stamp your mark on any video",
    "welcome_note": "Add custom text handles, transparent PNG logos, or repeating tiled copyright marks right on your iPhone. Full quality, original audio intact, zero uploads.",
    "private_note": "Rendered locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "on_device_tag": "On-device",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "video_default": "Video clip",
    "back": "Back",
    "watermark_label": "Watermark",
    "text_kind": "Text",
    "logo_kind": "Logo",
    "handle_hint": "Your handle or brand",
    "pick_logo": "Pick PNG logo",
    "style_position": "Style & position",
    "style_clean": "Clean",
    "style_badge": "Badge",
    "style_outline": "Outline",
    "style_tiled": "Tiled",
    "pos_tl": "Top L",
    "pos_tr": "Top R",
    "pos_center": "Center",
    "pos_bl": "Bot L",
    "pos_br": "Bot R",
    "appearance_label": "Color, opacity & size",
    "opacity_label": "Opacity",
    "size_label": "Size",
    "apply_mark": "Apply",
    "save": "Save",
    "applying_mark": "Applying watermark",
    "mark_ready": "Watermark ready",
    "watermarked_label": "Watermarked",
    "original_label": "Original",
    "export_failed_title": "Could not export video",
    "export_failed": "Export did not finish.",
    "unreadable": "Could not read this video.",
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
    "week_used": "This week's free video is used. With %@, watermark as many videos as you like.",
    "free_note": "Free: one saved video a week. %@ has no limit.",
    "pro_title": "Watermark every video offline",
    "today_note": "Stamp unlimited videos with custom text handles, PNG logos, or repeating tiled copyright marks at full quality with nothing to pay now.",
    "f1": "Unlimited watermarked videos",
    "f1_note": "No weekly limit, for clips of any length or resolution.",
    "f2": "Text, PNG logo & tiled marks",
    "f2_note": "Stamp your handle, transparent brand logo, or diagonal copyright grid.",
    "f4": "Color, opacity & placement",
    "f4_note": "Fine-tune exact opacity, size, style, and position with live preview.",
    "f3_note": "Rendered locally on your iPhone. Nothing is uploaded, and no account is needed.",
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
ios_dir = HERE.parent / "mark-ios/Localization"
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
        val = (cap.get(k) or cap_en.get(k) or "").replace("Yaptitle", "Yapmark")
        out[k] = numbered(swap_ios(val))

    suffix = FOLDER.get(lang, lang)
    folder = RES / (f"values-{suffix}" if suffix else "values")
    folder.mkdir(parents=True, exist_ok=True)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    if lang == "en":
        lines.append('    <string name="app_name" translatable="false">Yapmark</string>')
        lines.append('    <string name="pro_name" translatable="false">Yapmark Pro</string>')
    for k in sorted(out):
        lines.append(f'    <string name="{k}">{xml_escape(out[k])}</string>')
    lines.append("</resources>")
    (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")

print(f"Wrote strings.xml for {len(langs)} languages.")
