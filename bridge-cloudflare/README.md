# Snapshots Cloudflare bridge

Development-only relay and MCP endpoint for the Android debug build. It is separate from the public Snapshots app and does not deploy or modify the app's production website.

## Architecture

- One Cloudflare Worker handles pairing, relay commands, artifacts, and Streamable HTTP MCP.
- SQLite-backed Durable Objects persist one-time pairing records, device authorization metadata, per-IP pairing rate limits, and short-lived screenshot previews.
- The Android debug app connects outbound using TLS WebSocket. No inbound phone port is opened.
- The MCP endpoint exposes only pairing, allow-listed Snapshots commands, and device revocation.

## Deployed service

Worker name: `snapshots-test-bridge`

Endpoint: `https://snapshots-test-bridge.ericemamuzo.workers.dev`

Health route: `GET /health`

The Worker script and Durable Object namespaces have been deployed. The service is not operational for pairing until the two required secrets are configured.

## Required Cloudflare secrets

In Cloudflare Dashboard → Workers & Pages → `snapshots-test-bridge` → Settings → Variables and Secrets, add these as **Secret** values (not plain text variables):

- `RELAY_CONTROL_TOKEN` — at least 48 random bytes, hexadecimal or base64url.
- `MCP_ACCESS_TOKEN` — a separate, independently generated value of at least 48 random bytes.

Do not reuse the same value for both secrets. Do not put either secret in the Android APK, source code, GitHub, or a chat message.

After saving both secrets, the Worker will use them for controller/MCP authentication. The device token is separately generated at pairing time, expires after 12 hours, and is held in memory by the Android debug app.

## Pairing flow

1. The MCP client calls `create_pairing_code`.
2. The user enters the one-time eight-digit code in Settings → Remote testing bridge.
3. The phone exchanges it at `POST /v1/pairings/exchange` and receives a device-specific token and WSS URL.
4. ChatGPT or another connected MCP client calls `run_snapshots_command`.
5. To disconnect, use the app's visible disconnect control or call `revoke_snapshots_device`.

Pairing codes expire after five minutes and are single-use. Pairing attempts are rate-limited per IP. Device tokens expire after 12 hours. Screenshot previews are JPEG-only, limited to 4 MiB, and expire after five minutes. Only the allow-listed command set is accepted.

## MCP

Endpoint: `https://snapshots-test-bridge.ericemamuzo.workers.dev/mcp`

Transport: Streamable HTTP, bearer-token authentication.

Tools:
- `create_pairing_code`
- `run_snapshots_command`
- `revoke_snapshots_device`

ChatGPT's custom MCP connector availability is separate from this deployment. OpenAI currently documents custom MCP server connections for Business and Enterprise/Edu on ChatGPT web; this does not provide a direct connection from a Free mobile session.

## Validation

Run:
```sh
node --check src/worker.js
npx wrangler deploy --dry-run
```

The physical Android 9 pairing and command round-trip still need to be tested on the phone.
