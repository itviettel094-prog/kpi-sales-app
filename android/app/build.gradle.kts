plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.kpi.salesapp"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kpi.salesapp"
        minSdk = 24
        targetSdk = 34
        val buildNum = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNum
        versionName = "1.$buildNum"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Cho phép build APK không ký (debug) để GitHub Actions xuất file cài trực tiếp.
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")

    // Đăng nhập Google
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Thông báo đẩy Firebase
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-messaging")

    // Gọi API (OkHttp)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

        // Coroutines (chạy mạng nền, không đơ UI)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Số đỏ (badge) trên icon app, giống Zalo
    implementation("me.leolin:ShortcutBadger:1.1.22@aar")
}
