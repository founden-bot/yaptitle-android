# Yaptitle's page on Google Play

`listing/en-US.json` is the English page. Each of these Play languages gets a file of its own, `listing/<name>.json`, with the same keys: en-GB en-AU en-CA es-ES es-419 es-US pt-BR pt-PT fr-FR fr-CA de-DE it-IT nl-NL sv-SE tr-TR iw-IL ko-KR zh-CN zh-TW zh-HK ru-RU vi id ar. Only languages the app can hear have a page: a page in a language it cannot hear would promise what it does not do.

The iPhone app's page in the same language is `../captions-ios/Store/listing/<locale>.json` (iw-IL is `he`, ko-KR `ko`, zh-CN `zh-Hans`, zh-TW and zh-HK `zh-Hant`, ar `ar-SA`, es-419 and es-US `es-MX`, it-IT `it`, sv-SE `sv`, tr-TR `tr`, ru-RU `ru`): take its wording wherever the English says the same, so both read as one app. Differences: this is an Android phone (no iPhone, iOS, Photos, Apple), it does not translate captions, and it hears the 16 languages named.

- `title`: at most 30 characters, the words people there type first in Google Play for this, then ": Yaptitle". Read them with `python3 ../android/store/play.py suggest <country> <language> "<start>" ...` (a few calls, never many at once), starting from the iPhone app's name in that language.
- `shortDescription`: at most 80 characters: the other words people search (automatic, captions, subtitles, adding them, video), and that nothing is uploaded.
- `fullDescription`: the whole English one, same paragraphs and line breaks, plain and natural. The searched words come back naturally in the first sentence and the headings.
- No price, no rank, no "best", no "download now", no emoji, no other firm's name (TikTok, Instagram, YouTube, CapCut, YapCam) anywhere. "Reels", "shorts" as plain words are fine. Never an em dash (U+2014).
- `updateNotes` at most 500, `product.title` stays "Yaptitle Pro", `product.description` at most 80.
- `shots` and `captionWords`: the iPhone page's in that language, unchanged.

Check with `python3 store/listing.py <name> ...` in captions-android; it must say they are right.
