plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version set by the build: -PappVersion=1.0.N -PappCode=N.
val appVersion = (project.findProperty("appVersion") as String?) ?: "1.0.0"
val appCode = ((project.findProperty("appCode") as String?) ?: "1").toInt()

android {
    namespace = "com.ibrata2.ibratube"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ibrata2.ibratube"
        minSdk = 21  // car head units often run old Android (5 to 9)
        targetSdk = 35
        versionCode = appCode
        versionName = appVersion
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("ANDROID_KEYSTORE_FILE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    // One app for the car's head unit: wide screen, landscape only.
    defaultConfig {
        buildConfigField("boolean", "CAR", "true")
        manifestPlaceholders["appLabel"] = "IBRA TUBE"
        manifestPlaceholders["orientation"] = "sensorLandscape"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (System.getenv("ANDROID_KEYSTORE_FILE") != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    // One APK per processor type: the download engine (Python + yt-dlp + FFmpeg) is big for each.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    // a call that is newer than Android 5 without a version check stops the build (it would crash on an old head unit)
    lint {
        fatal += "NewApi"
        checkReleaseBuilds = true
        abortOnError = true
        textReport = true
        textOutput = file("${rootDir}/../lint.txt")
    }
}

val ytdl = "0.18.1"
dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:$ytdl")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$ytdl")
    // VLC: plays every video and sound format (MKV, AVI, HEVC, AV1, WMA, FLAC…) even where the screen's own decoder can't
    implementation("org.videolan.android:libvlc-all:3.6.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    testImplementation("junit:junit:4.13.2")
}
