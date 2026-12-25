# Keep ML Kit face detection bundled models and Media3 GL effects intact under R8.
-dontwarn com.google.mlkit.**
-keep class com.google.mlkit.vision.face.** { *; }
