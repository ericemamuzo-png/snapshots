plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "way.christo.snapshots.poc"
    compileSdk = 35

    sourceSets {
        getByName("main") {
            assets.srcDir("../../public/brand")
        }
    }

    defaultConfig {
        applicationId = "way.christo.snapshots.poc"
        minSdk = 28
        targetSdk = 32
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
