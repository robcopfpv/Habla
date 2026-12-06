plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.foodtrucktranslator"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.foodtrucktranslator"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-prototype"
    }

    signingConfigs {
        // A fixed, non-secret test key so each new build installs over the last one.
        // A private release key will be used for the Play Store.
        getByName("debug") {
            storeFile = rootProject.file("keystore/test-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Google ML Kit on-device translation: free, runs offline after a one-time ~30 MB model download.
    implementation("com.google.mlkit:translate:17.0.3")
}
