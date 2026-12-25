"""Writes Yapsteady Android strings in all 35 languages from ../steady-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

# Maps Android string key -> exact English key in steady-ios/Localization/strings.<lang>.json
SHARED = {
    "welcome": "Fix shaky videos on your iPhone",
    "welcome_note": "Choose a handheld clip. Smooth camera shake, lock the frame like a tripod, and save in full quality with zero black borders.",
    "fact_track": "Tracks camera shake frame by frame with Apple Vision.",
    "fact_compare": "Compare Before and After live with automatic edge-safe zoom.",
    "private_note": "Processed on this device. Original audio stays untouched.",
    "choose": "Choose a video",
    "choose_file": "Choose from Files",
    "sample_try": "Try our sample",
    "sample": "Sample video",
    "compare": "Hold to compare",
    "original": "Original",
    "split": "Split",
    "before": "Before",
    "after": "After",
    "shaky": "Shaky",
    "steady": "Steady",
    "motion_path": "Motion path",
    "preset_light": "Light",
    "preset_balanced": "Balanced",
    "preset_cinema": "Cinema",
    "tripod": "Tripod",
    "smoothness": "Smoothness",
    "max_crop": "Max crop",
    "analyzing": "Analyzing camera shake...",
    "shake_badge": "-%lld%% shake",
    "saved_detail": "Shake reduced by %lld%% with original audio intact.",
    "unreadable": "This video could not be opened.",
    "not_saved": "Could not finish exporting the stabilized video.",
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
    "week_used": "This week's free one is used. With %@, stabilize as many as you like.",
    "free_note": "Free: one video a week. %@ has no limit.",
    "pro_title": "Stabilize every shaky video",
    "today_note": "Smooth every handheld clip in full quality, with nothing to pay now.",
    "f1": "As many as you film",
    "f1_note": "No weekly limit, for videos of any length or resolution.",
    "f2": "Zero black borders",
    "f2_note": "Automatic edge-safe zoom removes shake without ugly dark corners.",
    "f4": "Tripod lock & smooth presets",
    "f4_note": "Switch from light hand-tremor fix to cinema glide or locked tripod.",
    "f3_note": "Runs locally with Apple Vision. Nothing is uploaded, and no account is needed.",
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

EXTRA_EN = {
    "saving": "Stabilizing video... %1$s",
    "saved_free": "That was this week's free one. With %1$s, stabilize without a limit.",
}

IOS_TERM_SWAPS = [
    ("your iPhone", "your phone"),
    ("on iPhone", "on your phone"),
    ("deinem iPhone", "deinem Handy"),
    ("tu iPhone", "tu teléfono"),
    ("votre iPhone", "votre téléphone"),
    ("sul tuo iPhone", "sul tuo telefono"),
    ("je iPhone", "je telefoon"),
    ("seu iPhone", "seu celular"),
    ("with Apple Vision", "on your phone"),
    ("Apple Vision", "on-device motion tracking"),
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
    ios_dir = HERE / "../steady-ios/Localization"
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

        saving_ios = ios.get("Stabilizing video...", "") if lang != "en" else "Stabilizing video..."
        out["saving"] = (saving_ios or "Stabilizing video...") + " %1$s"
        free_ios = ios.get("That was this week's free one.", "") if lang != "en" else ""
        out["saved_free"] = EXTRA_EN["saved_free"] if lang == "en" or not free_ios else free_ios

        suffix = FOLDER.get(lang, lang)
        folder = RES / (f"values-{suffix}" if suffix else "values")
        folder.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Yapsteady</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapsteady Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
