"""Writes Yapaudio Android strings in all 35 languages from ../audio-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

# Maps Android R.string.<key> -> exact English key in audio-ios/Localization/strings.en.json
SHARED = {
    "welcome": "Extract crisp audio from any video",
    "welcome_note": "Turn videos into M4A, lossless WAV, ALAC, or AIFF right on your iPhone. Trim on a live waveform, add smooth fades, and save without uploading.",
    "private_note": "Extracted locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "on_device_tag": "On-device",
    "formats_tag": "M4A · WAV · ALAC",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "video_default": "Video clip",
    "back": "Back",
    "trim_range": "Trim range",
    "reset": "Reset",
    "start_label": "Start",
    "duration_label": "Duration",
    "end_label": "End",
    "format_label": "Format",
    "kbps_format": "%lld kbps",
    "lossless_note": "Uncompressed / studio lossless audio",
    "fade_label": "Fade in & fade out",
    "normalize_label": "Normalize quiet audio",
    "extract_action": "Extract",
    "extracting": "Extracting audio...",
    "audio_ready": "Audio ready",
    "extract_failed_title": "Could not extract",
    "extract_failed": "Could not extract audio from this video.",
    "no_sound": "This video has no audio track.",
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
    "week_used": "This week's free extraction is used. With %@, extract as many as you like.",
    "free_note": "Free: one audio file a week. %@ has no limit.",
    "pro_title": "Extract audio from every video",
    "today_note": "Pull studio-quality M4A, WAV, ALAC, or AIFF audio from any video, with nothing to pay now.",
    "f1": "Unlimited extractions",
    "f1_note": "No weekly limit, for videos of any length or resolution.",
    "f2": "M4A, WAV, ALAC & AIFF",
    "f2_note": "Pick compressed AAC up to 320 kbps or uncompressed studio lossless.",
    "f4": "Waveform trim, fades & boost",
    "f4_note": "Keep only the exact clip you want with smooth fades and volume normalize.",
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
    ("M4A, WAV, ALAC & AIFF", "M4A & Lossless WAV"),
    ("M4A, WAV, ALAC, or AIFF", "M4A or lossless WAV"),
    ("M4A, lossless WAV, ALAC, or AIFF", "M4A or lossless WAV"),
    ("M4A · WAV · ALAC", "M4A · WAV"),
    (", ALAC, or AIFF", ""),
    (", ALAC, & AIFF", ""),
    (", ALAC & AIFF", ""),
    (", ALAC, AIFF", ""),
    ("ALAC, AIFF", "WAV"),
    ("ALAC/AIFF", "WAV"),
    ("ALAC", "WAV"),
    ("AIFF", "WAV"),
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
    if re.search(r"%\d\$@", text):
        return re.sub(r"%(\d)\$@", r"%\1$s", text)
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
    ios_dir = HERE / "../audio-ios/Localization"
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
            lines.append('    <string name="app_name" translatable="false">Yapaudio</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapaudio Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
