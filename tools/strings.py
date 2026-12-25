"""Writes Yapmask Android strings in all 35 languages from ../mask-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

# Maps Android string key -> exact English key in mask-ios/Localization/strings.<lang>.json
SHARED = {
    "welcome": "Remove or swap any background",
    "welcome_note": "Choose a video or photo. Blur a messy room, drop in a backdrop, or cut out the subject on your iPhone.",
    "fact_blur": "Soften a distracting room with studio blur.",
    "fact_swap": "Swap in a clean color, green screen, or custom photo.",
    "private_note": "Processed on this device. Nothing is uploaded.",
    "done_on_device": "Processed on this device. Nothing is uploaded.",
    "choose": "Choose a video",
    "choose_photo": "Choose a photo",
    "choose_file": "Choose from Files",
    "sample_try": "Try our sample",
    "sample": "Sample video",
    "photo": "Photo",
    "compare": "Hold to compare",
    "original": "Original",
    "mode_blur": "Blur",
    "mode_color": "Color",
    "mode_photo": "Photo",
    "mode_cutout": "Cutout",
    "blur_strength": "Blur strength",
    "edge_softness": "Edge softness",
    "bg_white": "White",
    "bg_dark": "Dark",
    "bg_sand": "Sand",
    "bg_navy": "Navy",
    "bg_green": "Green",
    "bg_emerald": "Emerald",
    "bg_dusk": "Dusk",
    "pick_bg_photo": "Choose background photo",
    "change_bg_photo": "Change background photo",
    "cutout_photo_note": "Saves a lossless transparent PNG with the background removed.",
    "unreadable": "Could not open this video or photo.",
    "not_saved": "Could not save this file. Try again.",
    "try_again": "Try again",
    "play": "Play",
    "pause": "Pause",
    "save": "Save",
    "delete": "Delete",
    "delete_ask": "Delete this from %@?",
    "delete_note": "What you saved to Photos stays there.",
    "cancel": "Cancel",
    "share": "Share",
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
    "saved_free": "That was this week's free one. With %@, save without a limit.",
    "week_used": "This week's free one is used. With %@, edit as many as you like.",
    "free_note": "Free: one video or photo a week. %@ has no limit.",
    "pro_title": "Remove backgrounds in every video",
    "today_note": "Remove or replace backgrounds in every video, with nothing to pay now.",
    "f1": "As many as you make",
    "f1_note": "No weekly limit, for videos and photos of any length.",
    "f2": "Clean subject cutout",
    "f2_note": "Separates people from the room automatically with no green screen.",
    "f4": "Blur, color, photo, or cutout",
    "f4_note": "Soften a messy room, drop in a backdrop, or export green screen and alpha.",
    "f3_note": "Nothing is uploaded, and there is no account.",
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

SISTER = ["f3", "saved", "trial_then", "renews", "unreachable", "nothing_found", "no_room"]

# Android-only extras
EXTRA_EN = {
    "scanning": "Preparing cutout...",
    "saving": "Saving... %1$s",
    "cutout_video_note": "Video exports as Chroma Green MP4 for CapCut, Premiere, or OBS. Photos export as transparent PNG.",
}

IPHONE_SWAP = {
    "en": ("your iPhone", "your phone"),
    "de": ("deinem iPhone", "deinem Handy"),
    "es": ("tu iPhone", "tu teléfono"),
    "es-419": ("tu iPhone", "tu teléfono"),
    "fr": ("votre iPhone", "votre téléphone"),
    "it": ("sul tuo iPhone", "sul tuo telefono"),
    "nl": ("je iPhone", "je telefoon"),
    "pt-BR": ("seu iPhone", "seu celular"),
    "pt-PT": ("seu iPhone", "seu telemóvel"),
}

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

def main():
    cap_dir = HERE / "../captions-android/strings"
    cap_app = json.loads((cap_dir / "app.json").read_text())
    cap_en = {**cap_app.get("en", {}), **json.loads((cap_dir / "new.en.json").read_text())}
    ios_dir = HERE / "../mask-ios/Localization"
    langs = sorted(p.stem.split(".", 1)[1] for p in ios_dir.glob("strings.*.json"))
    for lang in langs:
        ios = json.loads((ios_dir / f"strings.{lang}.json").read_text())["app"]
        cap_new_file = cap_dir / f"new.{lang}.json"
        cap_new = json.loads(cap_new_file.read_text()) if cap_new_file.exists() else {}
        cap = {**cap_app.get(lang, {}), **cap_new}

        out = {}
        for k, ios_key in SHARED.items():
            val = ios_key if lang == "en" else (ios.get(ios_key) or ios_key)
            if k == "welcome_note" and lang in IPHONE_SWAP:
                a, b = IPHONE_SWAP[lang]
                val = val.replace(a, b)
            elif k == "welcome_note":
                val = val.replace("iPhone", "Android")
            out[k] = numbered(val)

        for k in SISTER:
            val = cap.get(k) or cap_en.get(k) or ""
            out[k] = numbered(val)

        # Android-specific strings: reuse localized "Saving..." prefix where possible
        saving_ios = ios.get("Saving video... %lld%%", "") if lang != "en" else ""
        if saving_ios and "%lld%%" in saving_ios:
            out["saving"] = saving_ios.replace("%lld%%", "%1$s")
        else:
            out["saving"] = EXTRA_EN["saving"]
        out["scanning"] = EXTRA_EN["scanning"] if lang == "en" else (ios.get("Clean subject cutout") or EXTRA_EN["scanning"]) + "..."
        out["cutout_video_note"] = EXTRA_EN["cutout_video_note"] if lang == "en" else (
            ios.get("Saves transparent video (HEVC with alpha). Use Green in Color mode for standard MP4.") or EXTRA_EN["cutout_video_note"]
        )

        suffix = FOLDER.get(lang, lang)
        folder = RES / (f"values-{suffix}" if suffix else "values")
        folder.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Yapmask</string>')
            lines.append('    <string name="pro_name" translatable="false">Yapmask Pro</string>')
        for k in sorted(out):
            lines.append(f'    <string name="{k}">{xml(out[k])}</string>')
        lines.append("</resources>")
        (folder / "strings.xml").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Wrote strings.xml for {len(langs)} languages.")

if __name__ == "__main__":
    main()
