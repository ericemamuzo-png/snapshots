plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    namespace = "way.christo.snapshots.poc"
    compileSdk = 35

    sourceSets {
        getByName("main") {
            assets.srcDir("../../public/brand")
            res.srcDir(layout.buildDirectory.dir("generated/snapshots-res"))
        }
    }

    tasks.register<Copy>("generateSnapshotsLauncherIcon") {
        from("../../public/brand/snapshots-icon-512.png")
        into(layout.buildDirectory.dir("generated/snapshots-res/drawable-nodpi"))
        rename { "snapshots_icon.png" }
    }

    tasks.named("preBuild").configure {
        dependsOn("generateSnapshotsLauncherIcon")
    }

    defaultConfig {
        applicationId = "way.christo.snapshots.poc"
        minSdk = 28
        targetSdk = 32
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD").orEmpty()
                keyAlias = System.getenv("ANDROID_KEY_ALIAS").orEmpty()
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD").orEmpty()
            }
        }
    }

    buildTypes {
        getByName("release") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
