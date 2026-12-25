# Yapclear for Android

Takes the background noise (traffic, wind, the sea, fans and hum) out of a video or a sound recording and keeps the voice, on the phone itself. Before and after are heard side by side in real time, a slider chooses how much of the place stays, and an optional toggle evens out the voice loudness. A video's picture is copied untouched, frame for frame. Nothing is uploaded, and there is no account.

Kotlin, Jetpack Compose, Media3, and Rust (`DeepFilterNet3` via `tract`), Android 10 and later. The same app exists for iPhone (`clear-ios/`). By the makers of [YapCam](https://yapcam.cc/remove-background-noise). Kept on branch `yapclear` of `founden-bot/yaptitle-android`.

- **Engine** (`engine/src/lib.rs`, `Engine.kt`): Rust JNI library compiled for `arm64-v8a`, `armeabi-v7a`, and `x86_64` with 16 KB ELF page alignment, running bundled DeepFilterNet3 (`deepfilternet3.bin`) at 48 kHz in 480-sample steps.
- **Cleaner & Levels** (`Cleaner.kt`, `Levels.kt`): decodes any video or audio recording via Media3 `MediaExtractorCompat` + `MediaCodec`, preserves exact audio timestamps and gaps (including Android 10 late-start audio tracks), resamples to 48 kHz, splits into aligned `voice.pcm` and `rest.pcm` (0-sample lag), and measures 20 Hz RMS/peak levels for waveform bars and -16 LUFS voice leveling.
- **Live playback** (`SoundJob.kt`): ExoPlayer with `MixAudioSink` (`ForwardingAudioSink`) reading `voice.pcm` + `rest.pcm` at `presentationTimeUs - streamOffsetUs`, giving instant Before/After switching and live slider/leveling preview locked to the video.
- **Saving** (`Save.kt`): encodes 48 kHz AAC `.m4a` and remuxes the original video track verbatim into `.mp4` (falling back to Media3 Transformer only for non-MP4 codecs like WebM VP9), publishing via MediaStore to `Movies/Yapclear` or `Music/Yapclear` with zero storage permissions.
- **Paying** (`Shop.kt`, `StoreShop.kt`, `ProPage.kt`): Google Play Billing (`yapclear_pro` yearly with 7-day free trial and monthly, plus `yapclear_pro_lifetime`). One saved file a week is free; the sample never counts.
- **Store & release** (`store/`): 42 Google Play listings (`listing/` + `listing.py`), country prices (`prices.json`), graphics (`graphics.mjs`), screenshots (`pictures.mjs`, `screens.sh`), signing (`sign.sh`), and publishing (`publish.py`).

Third-party notices: [NOTICE.md](NOTICE.md).
