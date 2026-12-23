# Snapshots Android capture proof of concept

This is an isolated native Android experiment. It does not replace or modify the Cloudflare Worker, the production app, or the existing Browser Use integration.

## What it currently contains

- A native Android Activity with a Chromium-based WebView browser and address/search field.
- Browser navigation and back controls.
- A Snap menu with visible-area and full-page PNG capture choices.
- Native MP4 recording using Android MediaProjection + MediaRecorder (H.264), not a screenshot-frame assembly pipeline.
- Selectable 1280×720 and 1920×1080 output dimensions.
- The browser controls and Android system bars are hidden while recording so the intended recording view is the webpage only.
- The Android Back action stops recording and finalizes the MP4.

## Compatibility target

- Minimum Android version: API 28 (Android 9).
- Target SDK: 32 for this initial compatibility experiment.
- WebView uses the installed Android System WebView / Chromium implementation.

## Important limitations to validate

1. MediaProjection captures the device display and scales it to the requested virtual-display output size. The MP4 dimensions can be 1280×720 or 1920×1080, but this does **not** prove that the webpage itself was rendered natively at those dimensions. Image detail may be limited by the phone's display and source rendering.
2. The app currently hides its controls during recording. Android Back stops the recording. A persistent stop notification / foreground service is not implemented.
3. Recording is intended for use while the Snapshots browser remains in the foreground. Leaving the app can cause other screen content to be captured; this must be prevented or handled before release.
4. Full-page WebView capture is experimental and needs testing on long pages, fixed elements, lazy-loaded images, cross-origin frames, and memory-constrained devices.
5. WebView does not share Chrome's cookies, tabs, extensions, or login session. It is a separate browser context.
6. The app is a proof of concept, not a production-ready browser. Download handling, popups, permissions, file uploads, safe browsing, URL allow/deny policy, privacy indicators, session persistence, and storage/export UX remain to be implemented.
7. No APK is considered verified until the Android build and runtime tests succeed on a real Android 9 device.

## Build

The GitHub Actions workflow builds a debug APK. The first successful CI run will publish it as a workflow artifact. This repository does not yet contain a Gradle wrapper; CI installs Gradle.

## Capture architecture

The current video path is:

`WebView displayed in the Snapshots Activity → Android MediaProjection virtual display → MediaRecorder surface → H.264 MP4`

Android's virtual display accepts explicit width and height. This controls the encoded output dimensions, but it does not by itself create an independent high-resolution webpage renderer. That distinction is a core acceptance test, not something this prototype claims to have solved.

## Official Android references

- WebView: https://developer.android.com/develop/ui/views/layout/webapps/webview
- MediaProjection: https://developer.android.com/reference/android/media/projection/MediaProjection
- MediaCodec: https://developer.android.com/reference/android/media/MediaCodec
