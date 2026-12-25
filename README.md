# Yapblur for Android

Automatically finds and tracks faces in any video or photo on your Android phone, lets you tap any face to blur or keep clear, add custom blur areas, pick Gaussian blur, Mosaic pixelation, or Solid cover, and save in full quality with zero uploads and no account.

Kotlin, Jetpack Compose, Media3 (ExoPlayer + Transformer + custom single-pass OpenGL ES `BlurGlEffect`), and Google ML Kit bundled on-device Face Detection (`16.1.7`), Android 10 and later. Sister app to `blur-ios/`. Kept on branch `yapblur` of `founden-bot/yaptitle-android`.

- **Engine** (`BlurEngine.kt`, `BlurModel.kt`): bundled on-device ML Kit face detection across sampled frames, IoU/proximity clustering into per-person tracks, and face thumbnail cropping.
- **Renderer** (`BlurGlEffect.kt`, `PhotoBlur.kt`): single OpenGL ES shader shared by live ExoPlayer preview and Media3 Transformer MP4 export; matching Bitmap renderer for full-resolution photos.
- **Saving** (`BlurJob.kt`): writes `.mp4` to `Movies/Yapblur` and `.jpg` to `Pictures/Yapblur` via MediaStore with zero storage permissions.
- **Billing** (`Shop.kt`, `StoreShop.kt`, `ProPage.kt`): Google Play Billing (`yapblur_pro` yearly with 7-day free trial and monthly, `yapblur_pro_lifetime`).
- **Store** (`store/`): localized Google Play listings (`listing.json`), prices (`prices.json`), icon and feature graphic (`graphics.mjs`), signing (`sign.sh`), and publishing (`publish.py`).
