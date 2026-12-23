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

test("MCP initializes and exposes only the three bridge tools", async (t) => {
  const f = await fixture(); t.after(f.close);
  const headers = {
    authorization: "Bearer " + ENV.accessToken,
    "content-type": "application/json",
    accept: "application/json, text/event-stream"
  };
  const initialize = await fetch(f.base + "/mcp", {
    method: "POST",
    headers,
    body: JSON.stringify({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: { name: "snapshots-ci-test", version: "1.0.0" }
      }
    })
  });
  const initText = await initialize.text();
  assert.equal(initialize.status, 200, initText);
  assert.match(initText, /protocolVersion/);

  const listed = await fetch(f.base + "/mcp", {
    method: "POST",
    headers,
    body: JSON.stringify({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} })
  });
  const toolsText = await listed.text();
  assert.equal(listed.status, 200, toolsText);
  assert.match(toolsText, /create_pairing_code/);
  assert.match(toolsText, /run_snapshots_command/);
  assert.match(toolsText, /revoke_snapshots_device/);
});

test("MCP pairing tool calls the relay and returns its one-time code", async (t) => {
  let called = false;
  const f = await fixture({
    fetchImpl: async (url, options) => {
      called = true;
      assert.equal(url, "https://relay.example/v1/pairings");
      assert.equal(options.method, "POST");
      return new Response(JSON.stringify({
        pairing_code: "12345678",
        expires_at: Date.now() + 300000,
        expires_in_seconds: 300
      }), { status: 201, headers: { "content-type": "application/json" } });
    }
  });
  t.after(f.close);
  const response = await fetch(f.base + "/mcp", {
    method: "POST",
    headers: {
      authorization: "Bearer " + ENV.accessToken,
      "content-type": "application/json",
      accept: "application/json, text/event-stream"
    },
    body: JSON.stringify({
      jsonrpc: "2.0",
      id: 3,
      method: "tools/call",
      params: { name: "create_pairing_code", arguments: {} }
    })
  });
  assert.equal(response.status, 200);
  const result = await response.json();
  assert.equal(called, true);
  assert.match(result.result.content[0].text, /12345678/);
});

test("MCP rejects a non-HTTPS relay URL at startup", () => {
  assert.throws(() => createBridgeMcpServer({
    ...ENV,
    relayBaseUrl: "http://relay.example"
  }), /valid HTTPS relay URL/);
});
