# Snapshots — Android app

Snapshots is a standalone Android app by Christo Way for browsing websites, capturing webpage snapshots and recording browsing sessions.

The repository now focuses on the Android application. The previous web application and browser-runtime experiments have been retired from the active source tree. If a web product is needed in the future, it will be rebuilt separately from scratch.

## Android project

The native Android proof of concept is in `android-poc/`.

- Android minimum SDK: 28 (Android 9)
- Native WebView browser
- Mobile, Tablet and Desktop display-mode controls
- Visible-area and segmented full-page webpage snapshots
- Webpage-only MP4 recording through a private app-owned virtual display
- In-app capture library
- Welcome page and app navigation
- Light and dark appearance options
- FAQ, About, Settings and Support sections

The private recording display and touch forwarding are implemented but still require physical-device validation. Tablet/desktop viewport accuracy and long-page capture behavior also need target-device checks before the APK is considered production-ready.

## Build

GitHub Actions runs unit tests, builds debug and release APKs, and runs Android instrumentation checks on API 28 and API 35 when Android project files change on `main` or when manually started.

Open **Actions → Android POC build and emulator tests** and download the `snapshots-android-poc-debug` artifact from a successful run.

## Brand assets

The existing Snapshots and Christo Way assets are retained in `public/brand/` and bundled into the Android app.

## Product direction

Snapshots is intended to be a public app. No private-access password, invitation code or account gate is part of the product direction.
