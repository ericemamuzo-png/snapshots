# Snapshots — Android app

Snapshots is a standalone Android app by Christo Way for browsing websites, capturing webpage snapshots and recording browsing sessions.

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

Some capabilities remain experimental. Independent virtual-display rendering, touch forwarding, accurate tablet/desktop viewport rendering and continuous high-resolution recording still require validation on target devices. Do not treat the current APK as the finished release.

## Automated testing

Testing uses GitHub Actions and Android Emulator. No MCP server, remote-control relay, Cloudflare Worker, pairing code or paid testing connector is required.

- Unit tests run on every relevant push and can be started manually.
- Instrumentation tests run inside Android Emulator on Android 9 (API 28) and a current Android version.
- Test output and failure logs are uploaded as workflow artifacts when available.
- Physical-device checks remain necessary for hardware-specific behavior on the Tecno Camon 12.

Open **Actions → Android POC build and emulator tests** to inspect results and download the debug APK from a successful run.

## Brand assets

The Snapshots and Christo Way assets are retained in `public/brand/` and bundled into the Android app.

## Product direction

Snapshots is a standalone public Android app. No private-access password, invitation code or account gate is part of the product direction.
