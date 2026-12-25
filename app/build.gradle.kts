plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The folders of src/main/res/values-*, written by tools/strings.py.
val languages = listOf("en", "ar", "b+es+419", "ca", "cs", "da", "de", "el", "es", "fi", "fr", "hi", "hr", "hu", "in", "it", "iw", "ja", "ko", "ms", "nb", "nl", "pl", "pt", "pt-rPT", "ro", "ru", "sk", "sv", "th", "tr", "uk", "vi", "zh-rCN", "zh-rTW")

android {
    namespace = "cc.yapcam.yapmask"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "cc.yapcam.yapmask"
        minSdk = 29
        targetSdk = 36
        versionCode = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
        versionName = rootProject.file("VERSION").readText().trim()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    androidResources { localeFilters += languages }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    bundle { language { enableSplit = false } }
    testOptions {
        unitTests.all {
            it.testLogging {
                events("failed", "standardOut")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.20.0")
    for (part in listOf("exoplayer", "common", "transformer", "effect", "ui")) {
        implementation("androidx.media3:media3-$part:1.11.2")
    }
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    implementation("com.android.billingclient:billing:9.2.1")
    implementation("com.google.android.play:review:2.0.2")
    implementation("androidx.fragment:fragment:1.9.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
}
