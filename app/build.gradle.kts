import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------------------------------------------------------------------------
// 签名凭据不再写死在源码里。
//
// 读取顺序：
//   1. 环境变量 DSH_PET_STORE_PASSWORD / DSH_PET_KEY_PASSWORD / DSH_PET_KEY_ALIAS
//      （适合 CI 或临时构建）
//   2. 本地文件 keystore/keystore.properties（已被 .gitignore 排除）
//
// 两者都没有时，release 与 debug 都不挂签名配置 —— 构建仍然能跑，
// 但产出的是未签名包（无法安装/升级）。这是刻意的：宁可构建失败得明显，
// 也不要把密码重新写回源码。
// ---------------------------------------------------------------------------
val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

fun credential(envName: String, propName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propName)?.takeIf { it.isNotBlank() }

val signStorePassword = credential("DSH_PET_STORE_PASSWORD", "storePassword")
val signKeyPassword = credential("DSH_PET_KEY_PASSWORD", "keyPassword")
val signKeyAlias = credential("DSH_PET_KEY_ALIAS", "keyAlias") ?: "dshpet"
val signStoreFile = keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }
    ?: rootProject.file("keystore/dshpet.jks")
val hasSigning = signStorePassword != null && signKeyPassword != null && signStoreFile.exists()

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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = signStoreFile
                storePassword = signStorePassword
                keyAlias = signKeyAlias
                keyPassword = signKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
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
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
