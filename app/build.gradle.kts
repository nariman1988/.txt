plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    // Recovered from the shipped APK: com.immortalmgs.txtvault, v1.2.2 (27)
    namespace = "com.immortalmgs.txtvault"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.immortalmgs.txtvault"
        minSdk = 23
        targetSdk = 35
        versionCode = 27
        versionName = "1.2.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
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
}

dependencies {
    // ViewCompat / WindowInsetsCompat for the system-bar insets listener
    implementation("androidx.core:core-ktx:1.13.1")
    // WebViewAssetLoader serves assets/www at https://appassets.androidplatform.net
    implementation("androidx.webkit:webkit:1.12.1")
}
