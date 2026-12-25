"""Writes Yapscribe Android strings in all 35 languages from ../scribe-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

# Maps Android R.string.<key> -> exact English key in scribe-ios/Localization/strings.en.json
SHARED = {
    "welcome": "Turn videos and audio into text",
    "welcome_note": "Transcribe interviews, lectures, voice memos, and videos right on your iPhone. Search every word and export TXT, Markdown, SRT, or VTT.",
    "private_note": "Nothing is uploaded. Your recording stays on your phone.",
    "on_device_tag": "On-device",
    "offline_langs_tag": "16 languages offline",
    "choose": "Choose video",
    "files_short": "Files",
    "sample_try": "Try sample video",
    "sample": "Sample clip",
    "recording_default": "Recording",
    "words_count": "%lld words",
    "copy_short": "Copy",
    "copied_banner": "Copied to clipboard",
    "export": "Export",
    "export_title": "Export transcript",
    "fmt_plain": "Plain text (.txt)",
    "fmt_timestamped": "Timestamped text (.txt)",
    "fmt_markdown": "Markdown notes (.md)",
    "fmt_srt": "Subtitles (.srt)",
    "fmt_vtt": "WebVTT (.vtt)",
    "saved_title": "Transcript saved",
    "downloading_model": "Downloading speech model",
    "transcribing_title": "Transcribing on-device",
    "model_download_failed": "Could not download the speech model. Check your connection and try again.",
    "no_sound": "This video has no sound.",
    "no_words": "No words were heard. Check that the language is the one spoken.",
    "unreadable": "This video could not be loaded.",
    "timestamps_label": "Timestamps",
    "clean_text_label": "Clean text",
    "search_short": "Search",
    "search_hint": "Search spoken words",
    "edit_short": "Edit",
    "edit_title": "Edit transcript",
    "spoken_language": "Spoken language",
    "try_again": "Try again",
    "save": "Save",
    "delete": "Delete",
    "delete_ask": "Delete this from %@?",
    "delete_note": "Original media files stay untouched in your library.",
    "cancel": "Cancel",
    "share": "Share",
    "done": "Done",
    "close": "Close",
    "more": "More",
    "ok": "OK",
    "rate": "Rate %@",
    "share_app": "Share %@",
    "help": "Support",
    "privacy": "Privacy policy",
    "terms": "Terms of Use",
    "manage": "Manage subscription",
    "week_used": "This week's free export is used. With %@, transcribe and export as many as you like.",
    "free_note": "Free: one export a week. %@ has no limit.",
    "pro_title": "Transcribe every recording",
    "today_note": "Turn videos, interviews, lectures, and voice memos into text, with nothing to pay now.",
    "f1": "Unlimited transcripts",
    "f1_note": "No weekly limit, for videos and audio recordings of any length.",
    "f2": "TXT, Markdown, SRT & VTT",
    "f2_note": "Copy clean prose or export timestamped notes and subtitle files in one tap.",
    "f4": "Search & synced playback",
    "f4_note": "Find any spoken word, tap a line to jump straight there, and fix names inline.",
    "f3_note": "Transcribed locally on your iPhone in 40 languages. Nothing is uploaded.",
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

SISTER = ["f3", "saved", "trial_then", "renews", "unreachable", "nothing_found", "no_room", "play", "pause"]

IOS_TERM_SWAPS = [
    ("your iPhone", "your phone"),
    ("on iPhone", "on your phone"),
    ("in 40 languages", "in 16 languages"),
    ("40 languages", "16 languages"),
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
    ios_dir = HERE / "../scribe-ios/Localization"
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
            lines.append('    <string name="app_name" translatable="false">Yapscribe</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapscribe Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
