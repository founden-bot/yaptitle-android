# Keep ML Kit Selfie Segmentation bundled TFLite/MediaPipe JNI classes, Firebase ComponentRegistrar, and Media3 GL effects under R8.
-dontwarn com.google.mlkit.**
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.odml.**
-dontwarn com.google.mediapipe.**
-dontwarn org.tensorflow.**
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.odml.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class org.tensorflow.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
