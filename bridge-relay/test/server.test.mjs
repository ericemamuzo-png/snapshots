import test from "node:test";
import assert from "node:assert/strict";
import { WebSocket } from "ws";
import { createRelayServer } from "../src/server.mjs";

const CONTROL = "test-control-token-that-is-long-enough-1234567890";

async function fixture(options = {}) {
  const relay = createRelayServer({ controlToken: CONTROL, publicWssUrl: "wss://relay.example", ...options });
  const address = await relay.listen(0, "127.0.0.1");
  const base = "http://127.0.0.1:" + address.port;
  return { relay, base, close: () => relay.close() };
}
const auth = { authorization: "Bearer " + CONTROL, "content-type": "application/json" };
const post = (base, path, body, headers = {}) => fetch(base + path, {
  method: "POST", headers: { "content-type": "application/json", ...headers }, body: JSON.stringify(body)
});

test("health endpoint does not expose secrets", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await fetch(f.base + "/health");
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { ok: true, service: "snapshots-test-bridge-relay" });
});

test("pairing creation requires control authorization", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await post(f.base, "/v1/pairings", {});
  assert.equal(response.status, 401);
});

test("pairing code is one-time and returns a device token", async (t) => {
  const f = await fixture(); t.after(f.close);
  const created = await post(f.base, "/v1/pairings", {}, auth);
  assert.equal(created.status, 201);
  const { pairing_code } = await created.json();
  assert.match(pairing_code, /^\d{8}$/);

  const exchanged = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  assert.equal(exchanged.status, 201);
  const device = await exchanged.json();
  assert.match(device.device_id, /^[0-9a-f-]{36}$/i);
  assert.ok(device.device_token.length >= 40);
  assert.equal(device.websocket_url, "wss://relay.example/v1/device/socket/" + device.device_id);

  const replay = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  assert.equal(replay.status, 401);
});

test("paired device tokens expire after twelve hours", async (t) => {
  let clock = 1_800_000_000_000;
  const f = await fixture({ now: () => clock }); t.after(f.close);
  const created = await post(f.base, "/v1/pairings", {}, auth);
  const { pairing_code } = await created.json();
  const exchanged = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  assert.equal(exchanged.status, 201);
  const device = await exchanged.json();
  assert.equal(device.expires_at, clock + 12 * 60 * 60 * 1000);
  clock += 12 * 60 * 60 * 1000 + 1;
  const reconnect = new WebSocket(("ws://" + new URL(f.base).host + device.websocket_path), {
    headers: { authorization: "Bearer " + device.device_token }
  });
  const rejected = await new Promise((resolve) => {
    reconnect.once("unexpected-response", (_request, response) => resolve(response.statusCode));
    reconnect.once("error", () => resolve(401));
  });
  assert.equal(rejected, 401);
});

test("paired device can upload a short-lived screenshot preview for MCP retrieval", async (t) => {
  const f = await fixture(); t.after(f.close);
  const created = await post(f.base, "/v1/pairings", {}, auth);
  const { pairing_code } = await created.json();
  const exchanged = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  const device = await exchanged.json();
  const bytes = Buffer.from([0xff, 0xd8, 0xff, 0xd9]);
  const uploaded = await fetch(f.base + "/v1/device/artifacts/" + device.device_id, {
    method: "POST",
    headers: {
      authorization: "Bearer " + device.device_token,
      "content-type": "image/jpeg"
    },
    body: bytes
  });
  assert.equal(uploaded.status, 201);
  const artifact = await uploaded.json();
  assert.equal(artifact.device_id, device.device_id);
  assert.equal(artifact.bytes, bytes.length);
  assert.equal(artifact.expires_in_seconds, 300);

  const retrieved = await fetch(f.base + "/v1/devices/" + device.device_id + "/artifacts/" + artifact.artifact_id, {
    headers: auth
  });
  assert.equal(retrieved.status, 200);
  assert.equal(retrieved.headers.get("content-type"), "image/jpeg");
  assert.deepEqual(Buffer.from(await retrieved.arrayBuffer()), bytes);
});

test("artifact upload rejects a missing or invalid device token", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await fetch(f.base + "/v1/device/artifacts/12345678-1234-1234-1234-123456789012", {
    method: "POST",
    headers: { "content-type": "image/jpeg" },
    body: Buffer.from([1, 2, 3])
  });
  assert.equal(response.status, 401);
});

test("authenticated relay forwards allow-listed commands and matches response IDs", async (t) => {
  const f = await fixture(); t.after(f.close);
  const created = await post(f.base, "/v1/pairings", {}, auth);
  const { pairing_code } = await created.json();
  const exchanged = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  const device = await exchanged.json();

  const ws = new WebSocket(("ws://" + new URL(f.base).host + device.websocket_path), {
    headers: { authorization: "Bearer " + device.device_token }
  });
  await new Promise((resolve, reject) => {
    ws.once("open", resolve);
    ws.once("error", reject);
  });
  t.after(() => { if (ws.readyState === WebSocket.OPEN) ws.close(); });

  ws.on("message", (data) => {
    const command = JSON.parse(data.toString());
    ws.send(JSON.stringify({ id: command.id, ok: true, result: { page: "Browser" } }));
  });
  const command = {
    id: "test-command-1",
    command: "device.status",
    expires_at: Date.now() + 20_000,
    args: {}
  };
  const result = await post(f.base, "/v1/commands", { device_id: device.device_id, request: command }, auth);
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { id: "test-command-1", ok: true, result: { page: "Browser" } });
});

test("relay rejects commands outside the allow-list", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await post(f.base, "/v1/commands", {
    device_id: "00000000-0000-0000-0000-000000000000",
    request: { id: "bad", command: "system.shell", expires_at: Date.now() + 1000, args: {} }
  }, auth);
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: "command_rejected" });
});

test("revocation closes the device connection and invalidates its token", async (t) => {
  const f = await fixture(); t.after(f.close);
  const created = await post(f.base, "/v1/pairings", {}, auth);
  const { pairing_code } = await created.json();
  const exchanged = await post(f.base, "/v1/pairings/exchange", { code: pairing_code });
  const device = await exchanged.json();
  const ws = new WebSocket(("ws://" + new URL(f.base).host + device.websocket_path), {
    headers: { authorization: "Bearer " + device.device_token }
  });
  await new Promise((resolve, reject) => { ws.once("open", resolve); ws.once("error", reject); });
  const closed = new Promise((resolve) => ws.once("close", resolve));
  const revoked = await post(f.base, "/v1/devices/" + device.device_id + "/revoke", {}, auth);
  assert.equal(revoked.status, 200);
  await closed;
  const reconnect = new WebSocket(("ws://" + new URL(f.base).host + device.websocket_path), {
    headers: { authorization: "Bearer " + device.device_token }
  });
  const rejected = await new Promise((resolve) => {
    reconnect.once("unexpected-response", (_request, response) => resolve(response.statusCode));
    reconnect.once("error", () => resolve(401));
  });
  assert.equal(rejected, 401);
});
