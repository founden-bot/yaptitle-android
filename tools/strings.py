"""Writes the app's texts in every language: app/src/main/res/values*/strings.xml.

python3 tools/strings.py            from strings/app.json (made by `--take`) and strings/new.<language>.json
python3 tools/strings.py --take     first takes the texts both apps share from ../clear-ios/Localization into strings/app.json

The names on the left are Android's; the English on the right is the key the iPhone app's texts are kept under."""
import json, pathlib, re, sys
HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"
SHARED = {
 "welcome": "Only the voice stays", "welcome_note": "Choose a video or a recording. Traffic, wind, fans and hum go.", "same_picture": "Your picture stays exactly as you filmed it.", "private_note": "Cleaned on this device. Nothing is uploaded.", "any_length": "Videos and recordings of any length.",
 "choose": "Choose a video", "choose_recording": "Choose a recording", "sample_try": "Try our sample", "sample": "Sample video", "your_video": "Your video", "your_recording": "Your recording",
 "cleaning": "Taking the noise out…", "before": "Before", "after": "After", "removed": "Noise removed", "even": "Even, louder voice", "no_voice": "No voice was found. %@ keeps voices and takes out everything else, music too.",
 "silent": "There is no sound in this file.", "unreadable": "This file could not be read. Try another one.", "not_saved": "It could not be saved. Try again.", "try_again": "Try again",
 "play": "Play", "pause": "Pause", "place_video": "Place in the video", "place_recording": "Place in the recording", "save": "Save", "saving": "Saving… %@", "sound_file": "Sound file",
 "delete": "Delete", "delete_ask": "Delete this from %@?", "cancel": "Cancel", "share": "Share", "done": "Done", "close": "Close", "more": "More",
 "rate": "Rate %@", "share_app": "Share %@", "help": "Help", "privacy": "Privacy Policy", "terms": "Terms of Use", "manage": "Manage subscription",
 "that_was": "That was this week's free one. %@ has no limit.", "week_used": "This week's free one is used. With %@, clean as many as you like.", "free_note": "Free: one video or recording a week. %@ has no limit.", "pro_title": "Clear sound in every video", "today_note": "Clear sound in every video, with nothing to pay now.",
 "f1": "As many as you make", "f1_note": "No weekly limit, for videos and recordings of any length.", "f2": "You choose how much", "f2_note": "Take out all of the noise, or leave a little of the place.", "f4": "Your picture stays as it is", "f4_note": "Only the sound changes. The video keeps its full quality.", "f3_note": "Nothing is uploaded, and there is no account.",
 "yearly": "Yearly", "monthly": "Monthly", "lifetime": "Lifetime", "per_year": "%@ / year", "per_month": "%@ / month", "once": "%@ once", "free_then": "Free for %@, then %@",
 "month_billed_yearly": "%@ a month, billed yearly", "any_time": "Cancel any time", "for_good": "Pay once, yours for good", "start_trial": "Start free trial", "buy_for": "Buy for %@", "subscribe_for": "Subscribe for %@",
 "go_on": "Continue", "best": "Best value", "today": "Today", "in_time": "In %@", "restore": "Restore purchases",
 "pro_on": "%@ is on.", "pending": "Your purchase is waiting for approval. %@ turns on as soon as it is approved.", "thanks": "Thank you for supporting %@.",
}
# Said by Yaptitle for Android already, where Google Play and the phone are spoken of.
SISTER = ["f3", "saved", "from_phone", "trial_then", "renews", "unreachable", "nothing_found"]
# Where the iPhone app's text speaks of an iPhone, or calls something as only an iPhone does.
ANDROID = {"de": {"f3": "Bleibt auf deinem Handy"},
 "es": {"f3": "Se queda en tu teléfono"},
 "es-419": {"f3": "Se queda en tu teléfono"},
 "fr": {"f3": "Tout reste sur votre téléphone"},
 "it": {"f3": "Resta sul tuo telefono"},
 "ja": {"f3": "スマートフォンの中だけで処理"},
 "nl": {"f3": "Blijft op je telefoon"},
 "ko": {"f3": "휴대전화 안에서만 처리"},
 "pt-BR": {"f3": "Fica no seu celular"},
 "pt-PT": {"f3": "Fica no seu telemóvel"},
 "zh-Hans": {"f3": "只留在你的手机上"},
 "zh-Hant": {"f3": "只留在你的手機上"}}
FOLDER = {"en": "", "id": "in", "he": "iw", "pt-BR": "pt", "pt-PT": "pt-rPT", "zh-Hans": "zh-rCN", "zh-Hant": "zh-rTW", "es-419": "b+es+419"}
def numbered(text: str) -> str:
    """Apple's %@ and %lld as Android wants them, each with its place."""
    if re.search(r"%\d\$@", text): return re.sub(r"%(\d)\$@", r"%\1$s", text)
    n = iter(range(1, 9))
    return re.sub(r"%(@|lld)", lambda m: f"%{next(n)}${'s' if m[1] == '@' else 'd'}", text)
def xml(text: str) -> str:
    return text.replace("&", "&amp;").replace("<", "&lt;").replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
def take():
    out = {}
    for f in sorted((HERE / "../clear-ios/Localization").glob("strings.*.json")):
        language = f.name.split(".")[1]; app = json.loads(f.read_text())["app"]
        out[language] = {name: numbered(key if language == "en" else app[key]) for name, key in SHARED.items()}
        sister = json.loads((HERE / "../captions-android/strings/app.json").read_text())[language] | json.loads((HERE / f"../captions-android/strings/new.{language}.json").read_text())
        out[language] |= {name: sister[name] for name in SISTER}
        out[language] |= ANDROID.get(language, {})
    (HERE / "strings/app.json").write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n")
def main():
    if "--take" in sys.argv: take()
    shared = json.loads((HERE / "strings/app.json").read_text()); own = json.loads((HERE / "strings/new.en.json").read_text()); bad = []
    signs = lambda t: sorted(re.findall(r"%\d\$[sd]|%%", t))
    for language, texts in shared.items():
        file = HERE / f"strings/new.{language}.json"
        more = json.loads(file.read_text()) if file.exists() else {}
        if set(more) != set(own): bad.append(f"{language}: own texts missing: {len(set(own) - set(more))}")
        every = {**texts, **more}
        for name, text in every.items():
            english = {**shared["en"], **own}[name]
            if not text or signs(text) != signs(english): bad.append(f"{language} {name}: {text!r} against {english!r}")
            if "\u2014" in text: bad.append(f"{language} {name}: em dash")
        folder = RES / ("values" + ("-" + FOLDER.get(language, language) if FOLDER.get(language, language) else "")); folder.mkdir(parents=True, exist_ok=True)
        fixed = '    <string name="app_name" translatable="false">Yapclear</string>\n    <string name="pro_name" translatable="false">Yapclear Pro</string>\n' if language == "en" else ""
        (folder / "strings.xml").write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + fixed + "".join(f'    <string name="{n}">{xml(t)}</string>\n' for n, t in every.items()) + "</resources>\n")
    tags = [{"id": "id", "he": "he", "pt-BR": "pt-BR"}.get(l, l) for l in shared]
    (RES / "xml").mkdir(exist_ok=True)
    (RES / "xml/locales.xml").write_text('<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n' + "".join(f'    <locale android:name="{t}"/>\n' for t in sorted(tags, key=lambda t: (t != "en", t))) + "</locale-config>\n")
    print("\n".join(bad) or f"{len(shared)} languages written")
if __name__ == "__main__": main()
