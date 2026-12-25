# The Android app's own texts

Yaptitle writes captions (subtitles) on a video on the phone itself: choose a video, the words said in it are recognized and drawn on the picture, choose a look, save. "Yaptitle Pro" (never translated) removes the limit of one free video a week.

Most texts come from the iPhone app (`../captions-ios/Localization/strings.<language>.json`: the English text is the key). `new.en.json` holds the ones only Android has. Each language gets `new.<language>.json` with the same keys, for: de es es-419 fr it pt-BR pt-PT nl sv da nb pl tr ja ko uk cs fi hu ro el vi sk hr id ru ar he th zh-Hans zh-Hant ca hi ms.

- Use the words the iPhone texts of that language use for video, captions, save, subscription, lifetime, language, and the same way of addressing the reader.
- `../android/app/src/main/res/values-<language>/strings.xml` (our other app) has proven translations of nearly the same sentences under the names `renews`, `unreachable`, `nothing_found`, `learning`, `learning_failed`, `fetch_ask`: take their wording where the meaning is the same (its folder names: `in` is id, `iw` is he, `pt` is pt-BR, `zh-rCN`, `zh-rTW`; it has no es-419, pt-PT, ca, hi, ms). "Payments and subscriptions" is the name of a page in Google Play: use the name Google Play has in that language.
- Keep `%1$s`, `%1$d`, `%2$d` and `%%` exactly. In `hears` the number is always 16, so the noun takes the form that follows 16. `fetching` stands under a progress bar and `offline` under a language's name: short.
- "Saved to your phone" is a title: short. `from_phone` is a menu item: choosing a video from the phone's files.
- Never an em dash (U+2014). JSON with real characters, no \u escapes, and no backslash before an apostrophe.
