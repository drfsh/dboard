plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.therafsh.dboard"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.therafsh.dboard"
        // Android 8.0+. Everything newer (rounded display corners, blur, …) is guarded by SDK_INT.
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        // the speech engine's native libraries, for phones (ARM) only
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the local debug key so it can be sideloaded.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // The word list ships as a stored (uncompressed) asset so it can be memory-mapped cheaply.
    androidResources {
        noCompress += listOf("bin", "txt")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// The keyboard itself is plain framework Views + Canvas. The one library is for voice typing, the same as in the Rasa
// app: Vosk (Kaldi), on the phone; its POM brings JNA's AAR (the native code Vosk loads through). The models it reads,
// vosk-model-small-fa-0.42 (Persian) and vosk-model-small-en-us-0.15 (English), both Apache 2.0, are
// downloaded from Vosk's site when voice typing is first wanted (stt/ModelDownload.kt).
dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75")
}
