plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

import java.io.FileInputStream
import java.util.Properties

val signingProps = Properties()
signingProps.load(FileInputStream(rootProject.file("signing/signing.properties")))
val releaseStoreFile = rootProject.file(signingProps.getProperty("storeFile"))
val releaseStorePassword = signingProps.getProperty("storePassword")
val releaseKeyAlias = signingProps.getProperty("keyAlias")
val releaseKeyPassword = signingProps.getProperty("keyPassword")

android {
    // .txt v1.2.3 (28) - signed with the stable release key in signing/ (same key every build,
    // so updates install over the old app without signature conflicts)
    namespace = "com.immortalmgs.txtvault"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.immortalmgs.txtvault"
        minSdk = 23
        targetSdk = 35
        versionCode = 28
        versionName = "1.2.3"
    }

    signingConfigs {
        create("release") {
            storeFile = releaseStoreFile
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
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
