# Snapshots remote testing bridge

Status: design contract; not yet implemented or connected to ChatGPT.

## Implementation status (23 December 2026)

The repository now contains three separate prototype layers:

- Android debug source set: pairing-code exchange client, in-memory pairing session, outbound WSS transport, on-device pairing screen, and an allow-listed UI command handler.
- `bridge-relay/`: Node relay with one-time pairing codes, hashed per-device tokens (12-hour expiry), command forwarding, response correlation, rate limits, and revocation.
- `bridge-mcp/`: stateless Streamable HTTP MCP service with tools to create a pairing code, run an allow-listed command, and revoke a device.

The relay stores pairing and device state in memory. Restarting it invalidates all active pairings and tokens. It is prototype-only and has not been deployed. The MCP service has not been connected to ChatGPT or an API agent.

The Android debug handler currently enables only:
- `device.status`
- `app.navigate`
- `browser.open`, `browser.navigate`, `browser.reload`, `browser.back`, `browser.forward`, `browser.set_viewport`, `browser.get_state`, `browser.tap`, `browser.scroll`
- `capture.viewport`, `capture.list`
- `gallery.open`

Other commands listed later in this design document remain planned and must not be exposed by the relay/MCP service until implemented and tested. The debug bridge can also transfer a captured viewport preview:
- The Android app creates a JPEG preview no wider than 1280 pixels.
- Upload uses the paired device token over HTTPS; the original local PNG remains unchanged.
- Relay accepts JPEG previews up to 4 MiB, limits uploads to 10 per device per minute, retains at most five per device and 100 total, and expires them after five minutes.
- MCP retrieves the preview and returns it as image content so a connected controller can inspect the actual capture.
- These are temporary test previews, not a replacement for the local Snapshots gallery.

The Android 9 Tecno device has not yet been paired or tested with the bridge.

## Goal

Allow an authorised testing agent to operate a development instance of Snapshots, observe the actual app state, and retrieve test outputs. The bridge must not be present in production builds and must not expose a general-purpose shell, arbitrary code execution, or unrestricted filesystem access.

## Architecture

1. A debug-only Android bridge runs inside Snapshots.
2. The device initiates an outbound TLS WebSocket connection to a relay. The app does not open an inbound port on the phone.
3. A separate authenticated MCP service exposes a narrow set of Snapshots testing tools to ChatGPT.
4. The MCP service validates each request, sends an allow-listed command through the relay, waits for the device response, and returns structured results and approved artifacts.
5. Emulator tests run in GitHub Actions. Physical-device tests use the same command contract after the user explicitly pairs the device.

The relay and MCP service are separate from the public website and from the Android browser's webpage renderer.

## Build isolation

- The bridge belongs in the Android `debug` source set or a dedicated `testing` build variant.
- Release APKs must not declare the bridge service, receiver, deep links, or debug control UI.
- No relay credentials, API keys, or permanent bearer tokens may be embedded in the APK.
- Pairing must be initiated by a person on the device. Use a short-lived one-time pairing code and rotateable device token.
- Use TLS, per-device authorisation, command expiry, replay protection, and an auditable command log.
- Provide a visible connected/testing indicator and a one-tap disconnect control.
- Do not expose arbitrary shell commands, arbitrary JavaScript evaluation, arbitrary file paths, or unrestricted file upload/download.

## Command envelope

Every command uses a versioned JSON envelope:

```json
{
  "protocol": "snapshots-test/1",
  "request_id": "unique-request-id",
  "device_id": "paired-device-id",
  "command": "browser.navigate",
  "args": {
    "url": "https://example.com"
  },
  "timeout_ms": 30000
}
```

Every response uses:

```json
{
  "protocol": "snapshots-test/1",
  "request_id": "unique-request-id",
  "device_id": "paired-device-id",
  "status": "ok",
  "result": {},
  "error": null,
  "observed_at": "ISO-8601 timestamp"
}
```

Errors use a stable code and safe diagnostic message. Commands must be idempotent where practical; commands that create or delete captures must include an explicit confirmation flag and return the affected capture identifier.

## Initial allow-listed commands

### Session and diagnostics
- `device.status`: app version, Android version, bridge state, current screen, active test session.
- `device.pair` / `device.disconnect`: complete or terminate user-authorised pairing.
- `diagnostics.logs`: retrieve bounded, redacted app logs for the active test session.
- `diagnostics.screenshot`: capture the app UI for debugging. This is distinct from a webpage-only capture and must be labelled accordingly.

### Browser
- `browser.open`: open the browser screen.
- `browser.navigate`: navigate to a valid HTTP(S) URL.
- `browser.reload`: reload the current page.
- `browser.back` / `browser.forward`: browser history navigation.
- `browser.set_viewport`: select Mobile, Tablet, or Desktop.
- `browser.get_state`: return URL, title, loading state, viewport mode, measured CSS viewport, and render status.
- `browser.tap`, `browser.scroll`, `browser.type_text`: bounded interactions with the visible webpage. Text entry must not be logged.

### Captures and gallery
- `capture.viewport`: capture the current webpage viewport.
- `capture.full_page`: capture a webpage as ordered segments with dimensions and overlap metadata.
- `capture.list`: list captures created in the active test session.
- `capture.inspect`: return dimensions, format, byte size, thumbnail, and integrity checks.
- `capture.delete_test_item`: delete only a capture marked as test-owned.

### Video
- `recording.start` / `recording.stop`: control website-only recording.
- `recording.status`: return state, duration, output dimensions, and dropped-frame statistics.
- `video.play`, `video.pause`, `video.seek`, `video.set_speed`: exercise the in-app video player.
- `video.get_state`: return playback position, duration, speed, and player state.

### Gallery and image viewer
- `gallery.open`, `gallery.open_item`: navigate the gallery and open a test-owned item.
- `image.zoom`, `image.pan`, `image.reset`: exercise image viewing.
- `app.navigate`: navigate only among the app's allow-listed screens (Home, Browser, Captures, Settings, FAQ, About, Support).

## Artifact handling

The bridge returns metadata first. Binary artifacts are transferred separately through short-lived, single-use download URLs issued by the relay. The MCP service validates that the artifact belongs to the paired device and active test session before returning it. Apply size limits and retention limits; never expose arbitrary device storage.

For full-page captures, report each segment's width, height, sequence number, scroll offset, overlap, and checksum. For MP4, report codec, dimensions, duration, frame rate, and audio policy.

## Safety and privacy

- The user must explicitly pair and may disconnect at any time.
- Only test-owned captures may be deleted by remote commands.
- Do not collect passwords, cookies, authentication headers, browser form contents, clipboard contents, contacts, or unrelated phone data.
- Redact URLs containing likely credentials or sensitive query parameters from logs.
- Remote navigation is limited to HTTP(S); dangerous schemes are rejected.
- Commands expire quickly and are rejected if replayed, malformed, oversized, or outside the allow-list.
- Production builds must fail a verification check if bridge classes or manifest components are included.

## Acceptance criteria

1. Release APK contains no bridge components or relay configuration.
2. Debug APK can pair only after an on-device user action.
3. ChatGPT-facing tools can query status and run one allow-listed command at a time.
4. Every command has a timeout, request ID, structured result, and audit entry.
5. The agent can navigate a test page, switch viewport modes, capture a page, inspect its image, and retrieve diagnostics.
6. The agent can test website-only recording and playback without ever recording the phone UI.
7. The same test contract works on an Android emulator and on the Android 9 Tecno device.
8. Disconnecting or revoking a device token immediately blocks further commands.
