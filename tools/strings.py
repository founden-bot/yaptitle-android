"""Writes Yaptone Android strings in all 36 languages from ../tone-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).resolve().parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Color grade & brighten video offline",
    "welcome_note": "Fix dark footage, apply 8 cinematic color looks, fine-tune Exposure, Contrast, Saturation, Warmth, and Vignette, and export clean MP4s offline with zero watermarks.",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Morning trail clip",
    "video_default": "Color graded clip",
    "back": "Back",
    "export_action": "Export",
    "save": "Save",
    "looks_label": "Color looks",
    "reset_label": "Reset",
    "adjustments_label": "Adjustments",
    "look_original": "Original",
    "look_brighten": "Brighten",
    "look_cinema": "Cinema",
    "look_golden": "Golden",
    "look_teal": "Teal",
    "look_vivid": "Vivid",
    "look_moody": "Moody",
    "look_noir": "Noir",
    "exposure_label": "Exposure",
    "contrast_label": "Contrast",
    "saturation_label": "Saturation",
    "warmth_label": "Warmth",
    "vignette_label": "Vignette",
    "grading_video": "Grading video",
    "video_ready": "Graded video ready",
    "export_failed": "Could not export video",
    "unreadable": "Could not open video",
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
    "week_used": "This week's free video is used. With %@, color grade as many videos as you like.",
    "free_note": "Free: one video a week. %@ has no limit.",
    "pro_title": "Color grade & brighten video offline",
    "today_note": "Brighten dark clips, apply 8 cinematic looks, fine-tune exposure and warmth, and export full-quality MP4s with nothing to pay now.",
    "f1": "Unlimited graded videos",
    "f1_note": "No weekly limit, for vlogs, Reels, Shorts, and 4K clips of any length.",
    "f2": "Brighten dark footage cleanly",
    "f2_note": "Lift shadows and adjust Exposure, Contrast, Saturation, Warmth, and Vignette.",
    "f4": "8 cinematic color looks",
    "f4_note": "Switch between Brighten, Cinema, Golden, Teal, Vivid, Moody, and Noir with live Before/After compare.",
    "f3_note": "GPU-rendered locally on your iPhone. Zero uploads, zero watermarks, no account.",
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
    "pt-PT": "pt-rPT", "fr-CA": "fr-rCA", "zh-Hans": "zh-rCN", "zh-Hant": "zh-rTW", "es-419": "b+es+419",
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
        .replace(">", "&gt;")
        .replace('"', '\\"')
        .replace("'", "\\'")
        .replace("\n", "\\n")
    )

def clean_ios_terms(text: str) -> str:
    for old, new in IOS_TERM_SWAPS:
        text = text.replace(old, new)
    return text

def sister_strings(lang: str) -> dict[str, str]:
    cap_res = HERE.parent / "captions-android/app/src/main/res"
    folder = FOLDER.get(lang, lang)
    path = cap_res / (f"values-{folder}" if folder else "values") / "strings.xml"
    if not path.exists():
        path = cap_res / "values/strings.xml"
    raw = path.read_text()
    out = {}
    for m in re.finditer(r'<string name="([^"]+)">(.*?)</string>', raw, re.S):
        out[m.group(1)] = m.group(2)
    return out

ios_dir = HERE.parent / "tone-ios/Localization"
en_app = json.loads((ios_dir / "strings.en.json").read_text())["app"]

count = 0
for p in sorted(ios_dir.glob("strings.*.json")):
    lang = p.stem.split(".", 1)[1]
    folder = FOLDER.get(lang, lang)
    out_dir = RES / (f"values-{folder}" if folder else "values")
    out_dir.mkdir(parents=True, exist_ok=True)

    app_map = json.loads(p.read_text())["app"]
    sis = sister_strings(lang)

    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    lines.append('    <string name="app_name" translatable="false">Yaptone</string>')
    lines.append('    <string name="pro_name" translatable="false">Yaptone Pro</string>')

    for k, en_key in SHARED.items():
        val = app_map.get(en_key) or en_app.get(en_key) or en_key
        val = clean_ios_terms(val)
        val = numbered(val)
        lines.append(f'    <string name="{k}">{xml_escape(val)}</string>')

    for sk in SISTER:
        if sk in sis:
            lines.append(f'    <string name="{sk}">{sis[sk]}</string>')

    lines.append("</resources>")
    (out_dir / "strings.xml").write_text("\n".join(lines) + "\n")
    count += 1

print(f"Wrote {count} Android strings.xml files")
