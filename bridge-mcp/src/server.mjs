import { createServer } from "node:http";
import { randomUUID, timingSafeEqual } from "node:crypto";

const PROTOCOL_VERSION = "2025-06-18";
const COMMANDS = [
  "device.status",
  "app.navigate",
  "browser.open", "browser.navigate", "browser.reload",
  "browser.back", "browser.forward", "browser.set_viewport",
  "browser.get_state", "browser.tap", "browser.scroll",
  "capture.viewport", "capture.list",
  "gallery.open"
];

const safeEqual = (a, b) => {
  const aa = Buffer.from(String(a || ""));
  const bb = Buffer.from(String(b || ""));
  return aa.length === bb.length && aa.length > 0 && timingSafeEqual(aa, bb);
};
const bearer = (request) => {
  const value = request.headers.authorization || "";
  return value.startsWith("Bearer ") ? value.slice(7) : "";
};
const sendJson = (res, status, data) => {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
    "mcp-protocol-version": PROTOCOL_VERSION
  });
  res.end(body);
};
async function readBody(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 16 * 1024) throw new Error("Request too large.");
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8"));
}
const rpcError = (id, code, message) => ({
  jsonrpc: "2.0",
  id: id ?? null,
  error: { code, message }
});
const rpcResult = (id, result) => ({ jsonrpc: "2.0", id, result });

export function createBridgeMcpServer({
  accessToken = process.env.MCP_ACCESS_TOKEN,
  relayBaseUrl = process.env.RELAY_BASE_URL,
  relayControlToken = process.env.RELAY_CONTROL_TOKEN,
  fetchImpl = fetch
} = {}) {
  if (!accessToken || accessToken.length < 32) throw new Error("MCP_ACCESS_TOKEN must be at least 32 characters.");
  let relayOrigin;
  try { relayOrigin = new URL(relayBaseUrl); } catch { relayOrigin = null; }
  if (!relayOrigin || relayOrigin.protocol !== "https:" || !relayOrigin.hostname ||
      relayOrigin.username || relayOrigin.password || relayOrigin.search || relayOrigin.hash) {
    throw new Error("RELAY_BASE_URL must be a valid HTTPS relay URL.");
  }
  if (!relayControlToken || relayControlToken.length < 32) throw new Error("RELAY_CONTROL_TOKEN must be at least 32 characters.");

  const relayRequest = async (path, payload) => {
    const response = await fetchImpl(relayBaseUrl.replace(/\/$/, "") + path, {
      method: "POST",
      headers: {
        authorization: "Bearer " + relayControlToken,
        "content-type": "application/json",
        accept: "application/json"
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(38_000)
    });
    const text = await response.text();
    let data;
    try { data = JSON.parse(text); } catch { throw new Error("Relay returned an invalid response."); }
    if (!response.ok) throw new Error(data.error || "Relay request failed.");
    return data;
  };

  const toolDefinitions = [
    {
      name: "create_pairing_code",
      description: "Create a one-time, five-minute pairing code. The user must enter it in the Snapshots debug build on their Android device.",
      inputSchema: { type: "object", properties: {}, additionalProperties: false }
    },
    {
      name: "run_snapshots_command",
      description: "Send one allow-listed test command to a paired Snapshots device. Commands expire within 20 seconds and return the device's structured response.",
      inputSchema: {
        type: "object",
        properties: {
          device_id: { type: "string", format: "uuid" },
          command: { type: "string", enum: COMMANDS },
          args: { type: "object", additionalProperties: true }
        },
        required: ["device_id", "command"],
        additionalProperties: false
      }
    },
    {
      name: "revoke_snapshots_device",
      description: "Immediately revoke a paired device token and close its active relay connection.",
      inputSchema: {
        type: "object",
        properties: { device_id: { type: "string", format: "uuid" } },
        required: ["device_id"],
        additionalProperties: false
      }
    }
  ];

  const callTool = async (name, args = {}) => {
    if (!args || typeof args !== "object" || Array.isArray(args)) {
      return { isError: true, content: [{ type: "text", text: "Tool arguments must be a JSON object." }] };
    }
    try {
      if (name === "create_pairing_code") {
        const result = await relayRequest("/v1/pairings", {});
        return { content: [{ type: "text", text: JSON.stringify(result) }] };
      }
      if (name === "run_snapshots_command") {
        const { device_id, command, args: commandArgs = {} } = args;
        if (typeof device_id !== "string" || !/^[0-9a-f-]{36}$/i.test(device_id) ||
            !COMMANDS.includes(command) || !commandArgs ||
            typeof commandArgs !== "object" || Array.isArray(commandArgs)) {
          return { isError: true, content: [{ type: "text", text: "Invalid device ID, command, or command arguments." }] };
        }
        const request = {
          id: randomUUID(),
          command,
          expires_at: Date.now() + 20_000,
          args: commandArgs
        };
        const result = await relayRequest("/v1/commands", { device_id, request });
        const content = [{ type: "text", text: JSON.stringify(result) }];
        const artifactId = result?.result?.artifact?.artifact_id;
        if (command === "capture.viewport" && typeof artifactId === "string" &&
            /^[0-9a-f-]{36}$/i.test(artifactId)) {
          const artifactResponse = await fetchImpl(
            relayBaseUrl.replace(/\/$/, "") + "/v1/devices/" + device_id + "/artifacts/" + artifactId,
            {
              method: "GET",
              headers: { authorization: "Bearer " + relayControlToken, accept: "image/jpeg" },
              signal: AbortSignal.timeout(15_000)
            }
          );
          if (!artifactResponse.ok) throw new Error("The screenshot preview could not be retrieved.");
          const mimeType = artifactResponse.headers.get("content-type") || "image/jpeg";
          if (mimeType !== "image/jpeg") throw new Error("The relay returned an unsupported image type.");
          const imageBytes = Buffer.from(await artifactResponse.arrayBuffer());
          if (!imageBytes.length || imageBytes.length > 4 * 1024 * 1024) {
            throw new Error("The screenshot preview has an invalid size.");
          }
          content.push({ type: "image", data: imageBytes.toString("base64"), mimeType });
        }
        return { content };
      }
      if (name === "revoke_snapshots_device") {
        const deviceId = args.device_id;
        if (typeof deviceId !== "string" || !/^[0-9a-f-]{36}$/i.test(deviceId)) {
          return { isError: true, content: [{ type: "text", text: "A valid device ID is required." }] };
        }
        const result = await relayRequest("/v1/devices/" + deviceId + "/revoke", {});
        return { content: [{ type: "text", text: JSON.stringify(result) }] };
      }
      return { isError: true, content: [{ type: "text", text: "Unknown tool." }] };
    } catch (error) {
      return { isError: true, content: [{ type: "text", text: error.message || "Tool execution failed." }] };
    }
  };

  const httpServer = createServer(async (req, res) => {
    const url = new URL(req.url || "/", "http://mcp.local");
    if (req.method === "GET" && url.pathname === "/health") {
      return sendJson(res, 200, { ok: true, service: "snapshots-test-bridge-mcp" });
    }
    if (url.pathname !== "/mcp" || req.method !== "POST") {
      return sendJson(res, 404, { error: "not_found" });
    }
    if (!safeEqual(bearer(req), accessToken)) {
      return sendJson(res, 401, { error: "unauthorized" });
    }
    if (req.headers.origin) {
      return sendJson(res, 403, { error: "browser_origin_not_allowed" });
    }
    const accept = req.headers.accept || "";
    if (!accept.includes("application/json") || !accept.includes("text/event-stream")) {
      return sendJson(res, 406, { error: "mcp_accept_header_required" });
    }
    if (!(req.headers["content-type"] || "").toLowerCase().startsWith("application/json")) {
      return sendJson(res, 415, { error: "json_content_type_required" });
    }

    let body;
    try {
      body = await readBody(req);
    } catch {
      return sendJson(res, 400, { error: "invalid_json" });
    }
    if (!body || body.jsonrpc !== "2.0" || typeof body.method !== "string") {
      return sendJson(res, 400, rpcError(body?.id, -32600, "Invalid JSON-RPC request."));
    }

    if (body.method.startsWith("notifications/")) {
      res.writeHead(202, { "cache-control": "no-store" });
      return res.end();
    }
    if (!Object.prototype.hasOwnProperty.call(body, "id")) {
      return sendJson(res, 400, rpcError(null, -32600, "A request ID is required."));
    }

    if (body.method === "initialize") {
      const requested = body.params?.protocolVersion;
      const supported = requested === PROTOCOL_VERSION ? requested : PROTOCOL_VERSION;
      return sendJson(res, 200, rpcResult(body.id, {
        protocolVersion: supported,
        capabilities: { tools: { listChanged: false } },
        serverInfo: { name: "snapshots-test-bridge", version: "0.1.0" }
      }));
    }
    if (body.method === "ping") return sendJson(res, 200, rpcResult(body.id, {}));
    if (body.method === "tools/list") {
      return sendJson(res, 200, rpcResult(body.id, { tools: toolDefinitions }));
    }
    if (body.method === "tools/call") {
      const name = body.params?.name;
      const args = body.params?.arguments ?? {};
      const result = await callTool(name, args);
      return sendJson(res, 200, rpcResult(body.id, result));
    }
    return sendJson(res, 200, rpcError(body.id, -32601, "Method not found."));
  });

  return {
    server: httpServer,
    listen(port = 0, host = "127.0.0.1") {
      return new Promise((resolve, reject) => {
        httpServer.once("error", reject);
        httpServer.listen(port, host, () => {
          httpServer.removeListener("error", reject);
          resolve(httpServer.address());
        });
      });
    },
    close() {
      return new Promise((resolve) => httpServer.close(() => resolve()));
    }
  };
}

if (process.argv[1] && new URL(import.meta.url).pathname === process.argv[1]) {
  const app = createBridgeMcpServer();
  const port = Number(process.env.PORT || 8788);
  app.listen(port, "0.0.0.0").then(() => {
    process.stdout.write("Snapshots MCP bridge listening on port " + port + "\n");
  }).catch((error) => {
    process.stderr.write(error.message + "\n");
    process.exitCode = 1;
  });
}
