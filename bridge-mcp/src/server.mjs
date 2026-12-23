import { createServer } from "node:http";
import { randomUUID, timingSafeEqual } from "node:crypto";
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/streamableHttp.js";
import { z } from "zod";

const COMMANDS = [
  "device.status", "device.disconnect",
  "diagnostics.logs", "diagnostics.screenshot",
  "app.navigate",
  "browser.open", "browser.navigate", "browser.reload",
  "browser.back", "browser.forward", "browser.set_viewport",
  "browser.get_state", "browser.tap", "browser.scroll",
  "browser.type_text",
  "capture.viewport", "capture.full_page", "capture.list",
  "capture.inspect", "capture.delete_test_item",
  "recording.start", "recording.stop", "recording.status",
  "video.play", "video.pause", "video.seek",
  "video.set_speed", "video.get_state",
  "gallery.open", "gallery.open_item",
  "image.zoom", "image.pan", "image.reset"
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
    "x-content-type-options": "nosniff"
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

export function createBridgeMcpServer({
  accessToken = process.env.MCP_ACCESS_TOKEN,
  relayBaseUrl = process.env.RELAY_BASE_URL,
  relayControlToken = process.env.RELAY_CONTROL_TOKEN,
  fetchImpl = fetch
} = {}) {
  if (!accessToken || accessToken.length < 32) throw new Error("MCP_ACCESS_TOKEN must be at least 32 characters.");
  if (!relayBaseUrl || !/^https:\/\//.test(relayBaseUrl)) throw new Error("RELAY_BASE_URL must use HTTPS.");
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

  const makeMcp = () => {
    const mcp = new McpServer({ name: "snapshots-test-bridge", version: "0.1.0" });

    mcp.tool(
      "create_pairing_code",
      "Create a one-time, five-minute pairing code. The user must enter it in the Snapshots debug build on their Android device.",
      {},
      async () => {
        try {
          const result = await relayRequest("/v1/pairings", {});
          return { content: [{ type: "text", text: JSON.stringify(result) }] };
        } catch (error) {
          return { isError: true, content: [{ type: "text", text: error.message }] };
        }
      }
    );

    mcp.tool(
      "run_snapshots_command",
      "Send one allow-listed test command to a paired Snapshots device. Commands expire within 20 seconds and return the device's structured response.",
      {
        device_id: z.string().uuid(),
        command: z.enum(COMMANDS),
        args: z.record(z.string(), z.unknown()).optional()
      },
      async ({ device_id, command, args = {} }) => {
        const request = {
          id: randomUUID(),
          command,
          expires_at: Date.now() + 20_000,
          args
        };
        try {
          const result = await relayRequest("/v1/commands", { device_id, request });
          return { content: [{ type: "text", text: JSON.stringify(result) }] };
        } catch (error) {
          return { isError: true, content: [{ type: "text", text: error.message }] };
        }
      }
    );

    mcp.tool(
      "revoke_snapshots_device",
      "Immediately revoke a paired device token and close its active relay connection.",
      { device_id: z.string().uuid() },
      async ({ device_id }) => {
        try {
          const result = await relayRequest("/v1/devices/" + device_id + "/revoke", {});
          return { content: [{ type: "text", text: JSON.stringify(result) }] };
        } catch (error) {
          return { isError: true, content: [{ type: "text", text: error.message }] };
        }
      }
    );
    return mcp;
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

    let body;
    try {
      body = await readBody(req);
    } catch {
      return sendJson(res, 400, { error: "invalid_json" });
    }

    const mcp = makeMcp();
    const transport = new StreamableHTTPServerTransport({ sessionIdGenerator: undefined });
    try {
      await mcp.connect(transport);
      res.on("close", () => {
        transport.close().catch(() => {});
        mcp.close().catch(() => {});
      });
      await transport.handleRequest(req, res, body);
    } catch {
      if (!res.headersSent) sendJson(res, 500, { error: "mcp_request_failed" });
      transport.close().catch(() => {});
      mcp.close().catch(() => {});
    }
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
