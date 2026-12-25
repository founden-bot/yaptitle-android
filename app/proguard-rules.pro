# Keep ML Kit face detection bundled models, Firebase ComponentRegistrar reflection, and Media3 GL effects under R8.
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**
-keep class com.google.mlkit.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
