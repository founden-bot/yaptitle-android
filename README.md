# Yaptitle for Android

Captions on the videos you already have. Choose a video, say which language is spoken in it, and every word appears on the picture as it is said. Pick a look, correct a word, save. The video never leaves the phone, and no watermark is put on it.
Kotlin and Jetpack Compose, Android 10 and later. The same app exists for iPhone. By the makers of [YapCam](https://yapcam.cc/captions).

- **Hearing** (`Ear.kt`, `Speech.kt`): speech recognition on the phone itself, with files fetched once per language (16 languages). It gives each word its moment in the video. The sound is read with media3's reader, not Android's own, which forgets on Android 10 that sound may begin later than the picture.
- **Captions** (`Captions.kt`): words into lines and lines into moments, also in writings without spaces, and the subtitle file (.srt). The rules have their own checks (`CaptionsTest.kt`).
- **Looks** (`Look.kt`, `Artist.kt`): 16 of them. One drawing is used on the screen and in the saved video, so what is seen is what is saved.
- **Saving** (`Save.kt`): media3 Transformer, in the video's own size and quality. HDR stays HDR where the phone can write it. Goes to Movies/Yaptitle.
- **Projects** (`Library.kt`, `Job.kt`): kept on the phone, so a video can be opened again and changed.
- **Screens** (`Home.kt`, `Editor.kt`, `ProPage.kt`): every word of them comes from `res/values-*`, written by `tools/strings.py` from `strings/`: English beside the iPhone app's own translations, 35 languages.
- **Paying** (`Shop.kt`, `StoreShop.kt`): Google Play Billing. One captioned video a week is free.
- **Build and test**: the `build` workflow runs the rules, builds the app and uses it on emulators with videos of every shape (`tools/videos.sh`, `EngineTest.kt`, `Walk.kt`); `try` and `arm` use a build that is already there on other Android versions and on ARM. Nothing is signed there.
- **Google Play page** (`store/`): `listing/` holds its texts, one file per language; `listing.py` checks and joins them; `prices.json` has every country's price; the `pictures` workflow takes the screens (once for the phones, once with `tablet`), `screens.sh` fetches them and `pictures.mjs` puts a line above each; `graphics.mjs` draws the icon and the feature graphic; `play-console.md` answers what the Console asks.
- **Release**: raise `VERSION`, run `build`, sign its bundle with `store/sign.sh` (the key exists only where releases are made), then `store/publish.py release` tries it at Google Play and, with `--send`, releases it. The very first one goes as a draft (`publish.py draft`), after `publish.py create` made what is sold.

What it is built with, and whose work that is: [NOTICE.md](NOTICE.md).
