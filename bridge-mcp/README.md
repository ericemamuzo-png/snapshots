# Snapshots MCP bridge

Separate MCP service for a future ChatGPT/API agent connection. It is not bundled in the Android APK and is not deployed automatically.

## Current status

Prototype source only. It exposes three tools:
- `create_pairing_code`
- `run_snapshots_command`
- `revoke_snapshots_device`

The service forwards requests to the separate relay. The relay must be reachable over HTTPS and must have the same `RELAY_CONTROL_TOKEN`.

## Environment

- `MCP_ACCESS_TOKEN`: at least 32 characters; authenticates incoming MCP HTTP requests.
- `RELAY_BASE_URL`: HTTPS base URL of the relay.
- `RELAY_CONTROL_TOKEN`: relay control credential. Keep server-side only.
- `PORT`: optional, defaults to 8788.

Start locally:

```sh
npm install
MCP_ACCESS_TOKEN="$(openssl rand -hex 32)" \
RELAY_BASE_URL="https://your-relay-host" \
RELAY_CONTROL_TOKEN="same-secret-configured-on-relay" \
npm start
```

MCP endpoint: `POST /mcp` using Streamable HTTP. Health endpoint: `GET /health`.

This prototype uses stateless Streamable HTTP requests. It has not yet been connected to ChatGPT. Direct custom MCP connector availability depends on the ChatGPT plan; an API-based agent is a separate, usage-billed route.

## Security boundary

Never put either server token in the Android APK. The phone receives only its own randomly generated device token after the user enters a one-time code. The relay and MCP server must be hosted behind TLS. The relay currently keeps pairings and device tokens in memory, so a process restart invalidates all pairings and sessions.
