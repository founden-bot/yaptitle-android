# Yaptwin for Android

Films with the front and the back camera at once. Afterwards the small picture goes wherever it looks best, the two change places at any moment, and one film is saved upright, square or wide. Nothing is uploaded, and there is no account.
Kotlin and Jetpack Compose, Android 10 and later. The same app exists for iPhone. By the makers of [YapCam](https://yapcam.cc/dual-camera). It is kept on the branch `yaptwin` of `yaptitle-android`, whose own app is another one; each has its own builds.

- **Cameras** (`Cameras.kt`): Camera2, one stream of each camera. Android says from version 11 on which phones run two at once, but many that can do not say so: there both are opened to see, and the answer is kept. A phone that cannot films one side after the other, with the first playing beside the second.
- **The camera screen** (`Stage.kt`): shows both as the video will be, and films each camera to a file of its own from the same moment on (`Film.kt`), so everything about the layout can be changed later.
- **One drawing** (`Glass.kt`, `Layout.kt`): the camera screen, the editor, photos and the saved video are all drawn by the same few lines of OpenGL ES, so what is seen is what is saved. The rules have their own checks (`RulesTest.kt`).
- **Editor** (`TakeJob.kt`, `Reel.kt`): plays both files together, goes to any frame, and writes the finished video frame by frame. The sound is taken over as it was recorded.
- **Takes** (`Take.kt`, `Library.kt`): kept on the phone, to open again and change.
- **Screens** (`CameraPage.kt`, `EditorPage.kt`, `TakesPage.kt`, `ProPage.kt`): every word of them comes from `res/values-*`, written by `tools/strings.py` from `strings/`, in 35 languages, most of it the iPhone app's own translations.
- **Paying** (`Shop.kt`, `StoreShop.kt`): Google Play Billing. Photos, and videos of up to 30 seconds, are free.
- **Build and test**: the `build` workflow runs the rules, builds the app and uses it on emulators (`Walk.kt`), with the emulator's own cameras and with clips in their place; `try` uses a build that is already there on other Android versions. Nothing is signed there.
- **Google Play page** (`store/`): `listing/` holds its texts, one file per language; `listing.py` checks and joins them; `prices.json` has every country's price; the `pictures` workflow takes the screens, `screens.sh` fetches them and `pictures.mjs` puts a line above each; `graphics.mjs` draws the icon and the feature graphic; `play-console.md` answers what the Console asks.
- **Release**: raise `VERSION`, run `build`, sign its bundle with `store/sign.sh` (the key exists only where releases are made), then `store/publish.py release` tries it at Google Play and, with `--send`, releases it. The very first one goes as a draft (`publish.py draft`), after `publish.py create` made what is sold.

The people in the sample video, and the libraries used: [NOTICE.md](NOTICE.md).
