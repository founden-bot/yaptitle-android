"""Writes Yapshrink Android strings in all 35 languages from ../shrink-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Shrink large videos on your iPhone",
    "welcome_note": "Choose a video. Pick a preset or exact target MB size, preview the quality, and save without watermarks.",
    "fact_target": "Hit exact MB limits for email, messaging, or saving space.",
    "fact_resize": "Resize 4K to 1080p, 720p, or 480p with HEVC or H.264.",
    "private_note": "Compressed on this device. Nothing is uploaded.",
    "choose": "Choose a video",
    "choose_file": "Choose from Files",
    "sample_try": "Try our sample",
    "sample": "Sample video",
    "compress": "Compress",
    "compressed": "Compressed",
    "estimated": "Estimated",
    "original": "Original",
    "saved_label": "Saved",
    "compare_original": "Compare original",
    "showing_original": "Showing original",
    "preset_tiny": "Tiny",
    "preset_balanced": "Balanced",
    "preset_sharp": "Sharp",
    "preset_target": "Target MB",
    "quality_label": "Quality",
    "target_label": "Target",
    "saved_detail": "Shrunk from %@ to %@ (-%lld%%).",
    "unreadable": "This video could not be opened.",
    "not_saved": "Could not finish compressing this video.",
    "try_again": "Try again",
    "save": "Save",
    "delete": "Delete",
    "delete_ask": "Delete this from %@?",
    "delete_note": "What you saved to Photos stays there.",
    "cancel": "Cancel",
    "share": "Share video",
    "done": "Done",
    "close": "Close",
    "more": "More",
    "ok": "OK",
    "rate": "Rate %@",
    "share_app": "Share %@",
    "help": "Help",
    "privacy": "Privacy Policy",
    "terms": "Terms of Use",
    "manage": "Manage subscription",
    "week_used": "This week's free one is used. With %@, compress as many as you like.",
    "free_note": "Free: one video a week. %@ has no limit.",
    "pro_title": "Compress every large video",
    "today_note": "Shrink every video to the exact size you need, with nothing to pay now.",
    "f1": "As many as you shrink",
    "f1_note": "No weekly limit, for videos of any length or resolution.",
    "f2": "Exact target file size",
    "f2_note": "Hit 8 MB, 15 MB, 25 MB, or any custom MB limit for email and chat.",
    "f4": "HEVC, H.264 & 4K to 480p",
    "f4_note": "Pick crisp resolution and modern HEVC compression with zero watermark.",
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

SISTER = ["f3", "saved", "trial_then", "renews", "unreachable", "nothing_found", "no_room", "play", "pause"]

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
    ios_dir = HERE / "../shrink-ios/Localization"
    langs = sorted(p.stem.split(".", 1)[1] for p in ios_dir.glob("strings.*.json"))
    for lang in langs:
        ios = json.loads((ios_dir / f"strings.{lang}.json").read_text())["app"]
        cap_new_file = cap_dir / f"new.{lang}.json"
        cap_new = json.loads(cap_new_file.read_text()) if cap_new_file.exists() else {}
        cap = {**cap_app.get(lang, {}), **cap_new}

        out = {}
        for k, ios_key in SHARED.items():
            val = ios_key if lang == "en" else (ios.get(ios_key) or ios_key)
            val = clean_ios_terms(val)
            out[k] = numbered(val)

        for k in SISTER:
            val = cap.get(k) or cap_en.get(k) or ""
            out[k] = numbered(val)

        comp_ios = ios.get("Compressing video...", "") if lang != "en" else "Compressing video..."
        out["compressing"] = (comp_ios or "Compressing video...") + " %1$s"
        free_ios = ios.get("That was this week's free one.", "") if lang != "en" else ""
        out["saved_free"] = "That was this week's free one. With %1$s, compress without a limit." if lang == "en" or not free_ios else free_ios

        suffix = FOLDER.get(lang, lang)
        folder = RES / (f"values-{suffix}" if suffix else "values")
        folder.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Yapshrink</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapshrink Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
