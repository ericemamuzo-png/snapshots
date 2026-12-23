# Snapshots test bridge relay

This is a separate, development-only relay service. It is not part of the Android APK and is not deployed by the Android workflow.

## Status

Prototype source only. The relay uses in-memory pairing/device state. Restarting the process invalidates all pairings and device tokens. Do not use this prototype for production or expose it publicly until persistent state, operational monitoring, TLS hosting, and security review are complete.

## Run locally

Requirements: Node.js 20 or newer.

```sh
npm install
RELAY_CONTROL_TOKEN="$(openssl rand -hex 32)" RELAY_PUBLIC_WSS_URL="wss://your-relay-host" npm start
```

The control token is required by the pairing coordinator and the future MCP service. Keep it on the server; never place it in the APK or paste it into ChatGPT.

## API

- `GET /health` — basic health only.
- `POST /v1/pairings` — requires the control bearer token; returns a one-time eight-digit code valid for five minutes.
- `POST /v1/pairings/exchange` — accepts `{"code":"12345678"}`; consumes the code once and returns a device ID, random device token and WebSocket path.
- `POST /v1/commands` — requires the control bearer token; forwards one allow-listed, expiring command to a connected device and waits for its matching response.
- `POST /v1/devices/{device_id}/revoke` — requires the control bearer token; revokes the token and closes its connection.

Device WebSocket authentication uses a per-device bearer token. The WebSocket endpoint is `/v1/device/socket/{device_id}`. Use TLS at the hosting edge and set the required `RELAY_PUBLIC_WSS_URL` to the public `wss://` origin (origin only, no path or query).

## Limits

- Pairing code lifetime: five minutes, single use.
- Pair exchange rate: ten attempts per IP per ten minutes.
- Command expiry: no more than thirty seconds.
- Maximum request/response message: 16 KiB.
- Maximum pending commands per device: eight.
- Command response timeout: 35 seconds.
- Only allow-listed Snapshots commands are forwarded.
- No shell, arbitrary code execution, arbitrary file paths or general-purpose proxying.

The Android debug transport currently expects a WebSocket URL and token. The on-device pairing screen/client still needs to call the exchange endpoint and assemble the returned WebSocket URL.
