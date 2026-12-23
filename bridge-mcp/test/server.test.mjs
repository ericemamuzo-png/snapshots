import test from "node:test";
import assert from "node:assert/strict";
import { createBridgeMcpServer } from "../src/server.mjs";

const ENV = {
  accessToken: "test-mcp-access-token-longer-than-32-characters",
  relayBaseUrl: "https://relay.example",
  relayControlToken: "test-relay-control-token-longer-than-32-characters"
};

async function fixture(overrides = {}) {
  const app = createBridgeMcpServer({ ...ENV, ...overrides });
  const address = await app.listen(0, "127.0.0.1");
  const base = "http://127.0.0.1:" + address.port;
  return { app, base, close: () => app.close() };
}

test("MCP health endpoint is public and does not expose credentials", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await fetch(f.base + "/health");
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { ok: true, service: "snapshots-test-bridge-mcp" });
});

test("MCP endpoint requires its own access token", async (t) => {
  const f = await fixture(); t.after(f.close);
  const response = await fetch(f.base + "/mcp", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "initialize", params: {} })
  });
  assert.equal(response.status, 401);
});

test("MCP rejects a non-HTTPS relay URL at startup", () => {
  assert.throws(() => createBridgeMcpServer({
    ...ENV,
    relayBaseUrl: "http://relay.example"
  }), /must use HTTPS/);
});
