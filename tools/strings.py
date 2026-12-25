"""Writes the app's texts in every language: app/src/main/res/values*/strings.xml.

python3 tools/strings.py            from strings/app.json (made by `--take`) and strings/new.<language>.json
python3 tools/strings.py --take     first takes the texts both apps share from ../captions-ios/Localization into strings/app.json

The names on the left are Android's; the English on the right is the key the iPhone app's texts are kept under."""
import json, pathlib, re, sys
HERE = pathlib.Path(__file__).parent.parent
RES = HERE / "app/src/main/res"
SHARED = {
 "welcome": "Captions for any video", "welcome_note": "Choose a video. What is said in it is written on it, word by word.",
 "private_note": "Your words are recognized on this device. Nothing is uploaded.", "no_watermark": "No watermark, and a subtitle file with every video.",
 "choose": "Choose a video", "sample_try": "Try it with our sample video", "sample": "Sample video", "rate": "Rate %@", "share_app": "Share %@", "help": "Help",
 "privacy": "Privacy Policy", "terms": "Terms of Use", "more": "More", "manage": "Manage subscription", "delete_ask": "Delete this video and its captions?", "delete": "Delete", "cancel": "Cancel",
 "looks": "Looks", "adjust": "Adjust", "edit_text": "Edit text", "words_at_once": "Words at a time", "one_word": "One word", "a_few": "A few", "a_line": "A line",
 "position": "Position", "top": "Top", "middle": "Middle", "bottom": "Bottom", "text_color": "Text color", "highlight_color": "Highlight color", "text_size": "Text size",
 "play": "Play", "pause": "Pause", "place": "Place in the video", "your_video": "Your video", "save": "Save", "saving": "Saving your video… %@", "not_saved": "The video could not be saved. Try again.",
 "share": "Share", "subtitle_file": "Subtitle file", "done": "Done", "close": "Close", "empty_line": "Empty a line to leave its caption out.", "spoken_language": "Spoken language",
 "write_again": "Write the captions again", "writes_anew": "Writes them anew from the video. Your corrections are replaced.", "writing": "Writing your captions…", "try_again": "Try again",
 "no_words": "No words were heard. Check that the language is the one spoken.", "unreadable": "This video could not be read. Try another one.", "silent": "This video has no sound to caption.",
 "which_language": "Which language is spoken in the video?", "write": "Write the captions",
 "every_video": "Captions on every video", "week_used": "This week's free video is used. With %@, caption as many as you like.", "that_was": "That was this week's free video. %@ has no limit.",
 "free_note": "Free: one captioned video a week. %@ has no limit.", "f1": "As many videos as you make", "f1_note": "No weekly limit, in full quality and without a watermark.",
 "f2": "Every look, every color", "f2_note": "Make it yours, and change it whenever you like.", "f3": "Stays on your phone", "f3_note": "Your voice is recognized on device. Nothing is uploaded.",
 "yearly": "Yearly", "monthly": "Monthly", "lifetime": "Lifetime", "per_year": "%@ / year", "per_month": "%@ / month", "once": "%@ once", "free_then": "Free for %@, then %@",
 "month_billed_yearly": "%@ a month, billed yearly", "any_time": "Cancel any time", "for_good": "Pay once, yours for good", "start_trial": "Start free trial", "buy_for": "Buy for %@", "subscribe_for": "Subscribe for %@",
 "go_on": "Continue", "best": "Best value", "today": "Today", "today_note": "Captions on every video, with nothing to pay now.", "in_time": "In %@", "restore": "Restore purchases",
 "pro_on": "%@ is on.", "pending": "Your purchase is waiting for approval. %@ turns on as soon as it is approved.", "thanks": "Thank you for supporting %@.", "example": "Your words, on your video",
}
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
    for f in sorted((HERE / "../captions-ios/Localization").glob("strings.*.json")):
        language = f.name.split(".")[1]; app = json.loads(f.read_text())["app"]
        out[language] = {name: numbered(key if language == "en" else app[key]) for name, key in SHARED.items()}
        if language == "en": out[language]["example"] = SHARED["example"]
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
        fixed = '    <string name="app_name" translatable="false">Yaptitle</string>\n    <string name="pro_name" translatable="false">Yaptitle Pro</string>\n' if language == "en" else ""
        (folder / "strings.xml").write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + fixed + "".join(f'    <string name="{n}">{xml(t)}</string>\n' for n, t in every.items()) + "</resources>\n")
    tags = [{"id": "id", "he": "he", "pt-BR": "pt-BR"}.get(l, l) for l in shared]
    (RES / "xml").mkdir(exist_ok=True)
    (RES / "xml/locales.xml").write_text('<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n' + "".join(f'    <locale android:name="{t}"/>\n' for t in sorted(tags, key=lambda t: (t != "en", t))) + "</locale-config>\n")
    print("\n".join(bad) or f"{len(shared)} languages written")
if __name__ == "__main__": main()
