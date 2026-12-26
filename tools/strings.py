"""Writes Yapgrid Android strings in all 35 languages from ../grid-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).resolve().parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Split-screen video collage offline",
    "welcome_note": "Combine 2 to 4 videos side by side, top & bottom, in a 2x2 grid, or picture-in-picture with custom borders, aspect ratios, and per-clip audio right on your iPhone with zero watermarks.",
    "grid_tag": "Side by side & 2x2",
    "choose": "Choose videos",
    "files_short": "Files",
    "sample_try": "Try sample collage",
    "sample": "Sample collage",
    "video_default": "Video collage",
    "back": "Back",
    "export_action": "Export",
    "save": "Save",
    "layout_label": "Layout",
    "layout_side": "Side by side",
    "layout_top": "Top & bottom",
    "layout_quad": "2x2 grid",
    "layout_pip": "PiP",
    "ratio_label": "Ratio",
    "audio_label": "Audio",
    "audio_all": "All audio",
    "audio_first": "Clip 1",
    "audio_second": "Clip 2",
    "mute_label": "Mute",
    "frame_label": "Frame",
    "border_label": "Border",
    "corners_label": "Corners",
    "building_collage": "Building split-screen video",
    "collage_ready": "Collage video ready",
    "export_failed_title": "Could not export collage",
    "export_failed": "Could not export the split-screen video.",
    "unreadable": "Add at least two videos to build a collage.",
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
    "week_used": "This week's free video is used. With %@, build as many split-screen collages as you like.",
    "free_note": "Free: one video a week. %@ has no limit.",
    "pro_title": "Put videos side by side offline",
    "today_note": "Combine 2 to 4 videos side by side, top & bottom, in a 2x2 grid, or picture-in-picture with custom borders, per-clip audio, and zero watermarks with nothing to pay now.",
    "f1": "Unlimited video collages",
    "f1_note": "No weekly limit, for split-screen videos of any length.",
    "f2": "5 layouts & 4 aspect ratios",
    "f2_note": "Side by side, top & bottom, 3-clip, 2x2 grid, and PiP in 9:16, 1:1, 4:5, or 16:9.",
    "f4": "Mix audio or pick one clip",
    "f4_note": "Play all clips together, keep Clip 1 or Clip 2 sound only, or mute cleanly.",
    "f3_note": "Rendered locally on your iPhone. Zero uploads, zero watermarks, no account.",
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
ios_dir = HERE.parent / "grid-ios/Localization"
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
        val = (cap.get(k) or cap_en.get(k) or "").replace("Yaptitle", "Yapgrid")
        out[k] = numbered(swap_ios(val))

    suffix = FOLDER.get(lang, lang)
    folder = RES / (f"values-{suffix}" if suffix else "values")
    folder.mkdir(parents=True, exist_ok=True)
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    if lang == "en":
        lines.append('    <string name="app_name" translatable="false">Yapgrid</string>')
        lines.append('    <string name="pro_name" translatable="false">Yapgrid Pro</string>')
    for k in sorted(out):
        lines.append(f'    <string name="{k}">{xml_escape(out[k])}</string>')
    lines.append("</resources>")
    (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")

print(f"Wrote strings.xml for {len(langs)} languages.")
