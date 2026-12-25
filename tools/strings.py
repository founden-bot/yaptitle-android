"""Writes Yapjoin Android strings in all 35 languages from ../join-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Merge video clips into one",
    "welcome_note": "Combine multiple clips in any order right on your iPhone. Match portrait or landscape framing, choose crisp cuts or smooth fades, and save without watermarks.",
    "private_note": "Merged locally on your iPhone. Nothing is uploaded, and no account is needed.",
    "on_device_tag": "On-device",
    "choose": "Choose videos",
    "files_short": "Files",
    "sample_try": "Try sample clips",
    "sample_merge": "Sample merge",
    "opening_clip": "Opening clip",
    "main_take": "Main take",
    "merged_video": "Merged video",
    "video_default": "Video clip",
    "back": "Back",
    "clips_label": "Clips",
    "clips_count": "%lld clips",
    "combined_label": "Combined",
    "ready_label": "Ready",
    "canvas_label": "Canvas",
    "clip_order": "Clip order",
    "add_clip": "Add clip",
    "aspect_ratio": "Aspect ratio",
    "aspect_auto": "Auto",
    "transition_label": "Transition",
    "clean_cut": "Clean cut",
    "smooth_fade": "Smooth fade",
    "merge_action": "Merge",
    "save": "Save",
    "merging_clips": "Merging clips...",
    "clips_merged_summary": "%lld clips merged into %@.",
    "free_used_note": "That was this week's free one.",
    "merge_failed_title": "Could not merge videos",
    "merge_failed": "Could not merge these videos.",
    "unreadable": "One of the video clips could not be read.",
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
    "week_used": "This week's free merge is used. With %@, combine as many videos as you like.",
    "free_note": "Free: one merged video a week. %@ has no limit.",
    "pro_title": "Merge every video cleanly",
    "today_note": "Combine unlimited clips with custom aspect ratios and smooth transitions, with nothing to pay now.",
    "f1": "Unlimited video merges",
    "f1_note": "No weekly limit, for any number of clips or video length.",
    "f2": "Auto, 9:16, 16:9 & 1:1 fit",
    "f2_note": "Combine portrait and landscape clips seamlessly with zero distortion.",
    "f4": "Cut or smooth fade transitions",
    "f4_note": "Reorder clips, mute individual clips, and join with clean cuts or fades.",
    "f3_note": "Merged locally on your iPhone. Nothing is uploaded, and no account is needed.",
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

EXTRA = {
    "clip_word": "Clip",
    "muted_short": "Muted",
    "sound_short": "Sound",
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
    ios_dir = HERE / "../join-ios/Localization"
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

        for k, en_val in EXTRA.items():
            out[k] = en_val

        for k in SISTER:
            val = cap.get(k) or cap_en.get(k) or ""
            out[k] = numbered(val)

        suffix = FOLDER.get(lang, lang)
        folder = RES / (f"values-{suffix}" if suffix else "values")
        folder.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Yapjoin</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapjoin Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
