plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.sami.pocketagent"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.sami.pocketagent"
        minSdk = 26
        // 28 on purpose: lets the app exec binaries it downloads later (busybox/proot), like Termux.
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("fixed") {
            storeFile = file("signing.keystore")
            storePassword = "pocketagent"
            keyAlias = "pocket"
            keyPassword = "pocketagent"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    lint { abortOnError = false; checkReleaseBuilds = false }
}

// Zero third-party dependencies: only the Kotlin stdlib + Android framework (org.json, HttpURLConnection).
