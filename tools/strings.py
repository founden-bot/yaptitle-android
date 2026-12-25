"""Writes Yapblur Android strings in all 35 languages from ../blur-ios/Localization and ../captions-android/strings.
python3 tools/strings.py
"""
import json, pathlib, re, sys

HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"

SHARED = {
    "welcome": "Blur faces in any video",
    "welcome_note": "Choose a video or photo. Faces are found and followed on your iPhone.",
    "fact_tap": "Tap any face to blur it or keep it clear.",
    "fact_area": "Add a blur box for plates, screens, or signs.",
    "private_note": "Blurred on this device. Nothing is uploaded.",
    "done_on_device": "Done on this device. Nothing is uploaded.",
    "choose": "Choose a video",
    "choose_photo": "Choose a photo",
    "choose_file": "Choose from Files",
    "sample_try": "Try our sample",
    "sample": "Sample video",
    "photo": "Photo",
    "scanning": "Finding faces…",
    "compare": "Compare original",
    "original": "Original",
    "blurred": "Blurred",
    "clear_state": "Clear",
    "add_area": "Add area",
    "area_n": "Area %lld",
    "style_blur": "Blur",
    "style_mosaic": "Mosaic",
    "style_solid": "Solid",
    "strength": "Strength",
    "oval": "Oval",
    "rectangle": "Rectangle",
    "drag_area": "Drag the box to move it, or the handle to resize.",
    "unreadable": "This file could not be read. Try another one.",
    "not_saved": "It could not be saved. Try again.",
    "try_again": "Try again",
    "play": "Play",
    "pause": "Pause",
    "save": "Save",
    "saving": "Saving… %@",
    "delete": "Delete",
    "delete_ask": "Delete this from %@?",
    "delete_note": "What you saved to Photos stays there.",
    "cancel": "Cancel",
    "share": "Share",
    "done": "Done",
    "close": "Close",
    "more": "More",
    "rate": "Rate %@",
    "share_app": "Share %@",
    "help": "Help",
    "privacy": "Privacy Policy",
    "terms": "Terms of Use",
    "manage": "Manage subscription",
    "that_was": "That was this week's free one. %@ has no limit.",
    "week_used": "This week's free one is used. With %@, blur as many as you like.",
    "free_note": "Free: one video or photo a week. %@ has no limit.",
    "pro_title": "Blur faces in every video",
    "today_note": "Blur faces and areas in every video, with nothing to pay now.",
    "f1": "As many as you make",
    "f1_note": "No weekly limit, for videos and photos of any length.",
    "f2": "Automatic face tracking",
    "f2_note": "Finds every face and follows it as it moves. Tap to keep anyone clear.",
    "f4": "Custom blur areas",
    "f4_note": "Cover plates, screens, or signs with blur, mosaic, or a solid shape.",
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

# Replace "iPhone" with natural phone wording in Android welcome_note where present.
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
    cap_app = json.loads((HERE / "../captions-android/strings/app.json").read_text())
    clr_app = json.loads((HERE / "../clear-android/strings/app.json").read_text())
    langs = []
    for f in sorted((HERE / "../blur-ios/Localization").glob("strings.*.json")):
        lang = f.name.split(".")[1]
        app = json.loads(f.read_text())["app"]
        every = {}
        for name, key in SHARED.items():
            raw = key if lang == "en" else app[key]
            if name == "welcome_note" and lang in IPHONE_SWAP:
                a, b = IPHONE_SWAP[lang]
                raw = raw.replace(a, b)
            raw = raw.replace("iPhone", "Android") if name == "welcome_note" else raw
            every[name] = numbered(raw)

        cap_new = json.loads((HERE / f"../captions-android/strings/new.{lang}.json").read_text())
        clr_new = json.loads((HERE / f"../clear-android/strings/new.{lang}.json").read_text())
        sister = {**cap_app.get(lang, {}), **cap_new, **clr_app.get(lang, {}), **clr_new}
        for name in SISTER:
            val = sister.get(name, "")
            if not val and name == "no_room":
                val = "Not enough free storage on this phone."
            every[name] = val

        # Ensure zero em-dashes
        for k, v in every.items():
            every[k] = v.replace("\u2014", ", ")

        suffix = FOLDER.get(lang, lang)
        folder = RES / ("values" + ("-" + suffix if suffix else ""))
        folder.mkdir(parents=True, exist_ok=True)
        fixed = (
            '    <string name="app_name" translatable="false">Yapblur</string>\n'
            '    <string name="pro_name" translatable="false">Yapblur Pro</string>\n'
            if lang == "en" else ""
        )
        (folder / "strings.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
            + fixed
            + "".join(f'    <string name="{k}">{xml(v)}</string>\n' for k, v in sorted(every.items()))
            + "</resources>\n"
        )
        langs.append(lang)

    tags = [{"id": "id", "he": "he", "pt-BR": "pt-BR"}.get(l, l) for l in langs]
    (RES / "xml").mkdir(exist_ok=True)
    (RES / "xml/locales.xml").write_text(
        '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n'
        + "".join(f'    <locale android:name="{t}"/>\n' for t in sorted(tags, key=lambda t: (t != "en", t)))
        + "</locale-config>\n"
    )
    print(f"{len(langs)} Android languages written.")

if __name__ == "__main__":
    main()
