# Snapshots — Android app

Snapshots is a standalone Android app by Christo Way for browsing websites, capturing webpage snapshots and recording browsing sessions.

The repository now focuses on the Android application. The previous web application and browser-runtime experiments have been retired from the active source tree. If a web product is needed in the future, it will be rebuilt separately from scratch.

## Android project

The native Android proof of concept is in `android-poc/`.

- Android minimum SDK: 28 (Android 9)
- Native WebView browser
- Mobile, Tablet and Desktop display-mode controls
- Snapshot capture and MP4 recording proof of concept
- In-app capture library
- Welcome page and app navigation
- Light and dark appearance options
- FAQ, About, Settings and Support sections

Some capabilities remain experimental. In particular, independent virtual-display rendering, touch forwarding, accurate tablet/desktop viewport rendering and continuous high-resolution recording must still be validated on target devices. Do not treat the current APK as the finished release.

## Build

A GitHub Actions workflow builds the debug APK when Android project files change on `main` or when manually started.

Open **Actions → Android POC build** and download the `android-poc-debug-apk` artifact from a successful run.

## Brand assets

The existing Snapshots and Christo Way assets are retained in `public/brand/` and bundled into the Android app.

## Product direction

Snapshots is intended to be a public app. No private-access password, invitation code or account gate is part of the product direction.
