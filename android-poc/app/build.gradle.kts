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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    debugImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
