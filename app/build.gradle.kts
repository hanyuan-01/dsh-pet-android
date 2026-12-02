plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dshpet"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.dshpet"
        minSdk = 26
        targetSdk = 34
        // 1.0.1 — the 106-clip rebuild. The version must go UP or an existing
        // 1.0.0 install is refused as a downgrade; this is the upgrade path the
        // brief asks to keep working.
        versionCode = 2
        versionName = "1.0.1"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/dshpet.jks")
            storePassword = "dshpet2026"
            keyAlias = "dshpet"
            keyPassword = "dshpet2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
        }
    }

    androidResources {
        noCompress += listOf("webp", "wav", "mp3")
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // on-device OCR for "看看屏幕" (bundled Chinese + Latin recogniser)
    implementation("com.google.mlkit:text-recognition-chinese:16.0.0")
}
