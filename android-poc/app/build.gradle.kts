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

    testOptions {\n        unitTests.isIncludeAndroidResources = true\n    }\n\n    defaultConfig {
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
\ndependencies {\n    testImplementation("junit:junit:4.13.2")\n}\n