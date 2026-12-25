# Yapsteady for Android

On-device shaky video stabilizer from YapCam (`cc.yapcam.yapsteady`). Uses pure-Kotlin 2-level pyramidal block-matching optical flow, Gaussian trajectory smoothing with Tripod Lock, exact zero-black-border auto-zoom, and a single-pass OpenGL ES 2.0 Media3 shader (`SteadyGlEffect`) shared by live ExoPlayer preview and full-quality Media3 Transformer MP4 export with original audio preserved untouched, zero uploads, zero storage permissions, and zero watermarks.
