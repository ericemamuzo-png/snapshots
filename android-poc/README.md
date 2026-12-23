# Snapshots Android capture proof of concept

This is an isolated native Android experiment. It does not replace or modify the Cloudflare Worker, production app, or existing Browser Use integration.

## Current milestone

The branch contains two separate experiments:

1. **Browser POC:** a WebView browser with address/search, navigation, Snap options, and an earlier MediaProjection recording path. That recording path mirrors the phone display and is not the target architecture.
2. **Virtual display test:** a separate test Activity creates an app-owned virtual display at 1280×720, hosts a single WebView inside a Presentation attached to that display, and sends the virtual display output to a TextureView preview on the phone.

The virtual display test deliberately does not include touch forwarding, OpenGL fan-out, or MP4 recording yet. Its only acceptance test is whether the Presentation-hosted WebView renders into the preview on a real Android 9 device.

## Compatibility target

- Minimum Android version: API 28 (Android 9).
- Target SDK: 32 for this initial compatibility experiment.
- WebView uses the installed Android System WebView / Chromium implementation.

## Next engineering stages

1. Verify virtual-display + Presentation + WebView rendering on the Tecno Camon 12.
2. If that passes, add a single SurfaceTexture/OpenGL pipeline to feed both the phone preview and an encoder input surface.
3. Add input forwarding from the preview to the one WebView on the Presentation, including scrolling, taps, text entry, and keyboard behavior.
4. Add continuous H.264 MP4 encoding from the independent virtual-display render, then test output resolution, frame pacing, audio policy, and resource use.
5. Only after these tests, replace the old MediaProjection recording path.

## Known limitations

- The virtual-display architecture is not yet verified on the user's physical phone.
- The existing MediaProjection recorder captures the phone display and can therefore not meet the independent-render requirement.
- The test Activity currently demonstrates display output only; it is not yet an interactive browser.
- Full-page PNG capture in the browser POC is experimental and may fail on long pages, lazy-loaded images, fixed elements, or cross-origin frames.
- WebView does not share Chrome's cookies, tabs, extensions, or login session.
- This is not a production-ready browser. Downloads, popups, permissions, file uploads, safe browsing, URL policies, session persistence, and storage/export UX remain unimplemented.

## Build

The GitHub Actions workflow builds a debug APK on pushes to `android-capture-poc`. A successful CI build proves compilation and packaging only; it does not prove runtime behavior on Android 9.

## Architecture under test

`Presentation-hosted WebView → app-owned virtual display → SurfaceTexture → TextureView preview`

The next target is to route the same rendered frames through OpenGL to both the live preview and a continuous video encoder. No screenshot-frame assembly will be used for video.

## Android references

- DisplayManager: https://developer.android.com/reference/android/hardware/display/DisplayManager
- Presentation: https://developer.android.com/reference/android/app/Presentation
- SurfaceTexture: https://developer.android.com/reference/android/graphics/SurfaceTexture
- WebView: https://developer.android.com/develop/ui/views/layout/webapps/webview
- MediaCodec: https://developer.android.com/reference/android/media/MediaCodec


Build trigger check: this commit intentionally updates an Android POC path so the branch build workflow can package the current test source.
