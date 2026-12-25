# Keep ML Kit Selfie Segmentation bundled TFLite/JNI classes, Firebase ComponentRegistrar, and Media3 GL effects under R8.
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-keep class com.google.mlkit.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
