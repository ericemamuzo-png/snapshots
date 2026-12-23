import { createServer } from "node:http";
import { randomBytes, randomInt, randomUUID, createHash, timingSafeEqual } from "node:crypto";
import { WebSocketServer, WebSocket } from "ws";

const MAX_BODY = 16 * 1024;
const MAX_ARTIFACT_BYTES = 4 * 1024 * 1024;
const ARTIFACT_TTL_MS = 5 * 60 * 1000;
const MAX_ARTIFACTS_PER_DEVICE = 5;
const MAX_ARTIFACTS_TOTAL = 100;
const MAX_PENDING = 8;
const PAIR_TTL_MS = 5 * 60 * 1000;
const DEVICE_TOKEN_TTL_MS = 12 * 60 * 60 * 1000;
const COMMAND_TTL_MAX_MS = 30 * 1000;
const RESPONSE_TIMEOUT_MS = 35 * 1000;
const ALLOWED_COMMANDS = new Set([
  "device.status",
  "app.navigate",
  "browser.open", "browser.navigate", "browser.reload",
  "browser.back", "browser.forward", "browser.set_viewport",
  "browser.get_state", "browser.tap", "browser.scroll",
  "capture.viewport", "capture.list",
  "gallery.open"
]);

const digest = (value) => createHash("sha256").update(value).digest("hex");
const safeEqual = (a, b) => {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const aa = Buffer.from(a);
  const bb = Buffer.from(b);
  return aa.length === bb.length && timingSafeEqual(aa, bb);
};
const bearer = (request) => {
  const value = request.headers.authorization || "";
  return value.startsWith("Bearer ") ? value.slice(7) : "";
};
const sendJson = (response, status, value) => {
  const body = JSON.stringify(value);
  response.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store",
    "x-content-type-options": "nosniff"
  });
  response.end(body);
};
const readBytes = async (request, maxBytes) => {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > maxBytes) throw Object.assign(new Error("Request body too large."), { status: 413 });
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
};
const readJson = async (request) => {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > MAX_BODY) throw Object.assign(new Error("Request body too large."), { status: 413 });
    chunks.push(chunk);
  }
  try {
    const parsed = JSON.parse(Buffer.concat(chunks).toString("utf8"));
    if (!parsed || Array.isArray(parsed) || typeof parsed !== "object") throw new Error();
    return parsed;
  } catch {
    throw Object.assign(new Error("A JSON object is required."), { status: 400 });
  }
};

export function createRelayServer({
  controlToken = process.env.RELAY_CONTROL_TOKEN,
  publicWssUrl = process.env.RELAY_PUBLIC_WSS_URL || "",
  now = () => Date.now()
} = {}) {
  if (!controlToken || controlToken.length < 32) {
    throw new Error("RELAY_CONTROL_TOKEN must be at least 32 characters.");
  }
  let publicSocketOrigin;
  try { publicSocketOrigin = new URL(publicWssUrl); } catch { publicSocketOrigin = null; }
  if (!publicSocketOrigin || publicSocketOrigin.protocol !== "wss:" ||
      !publicSocketOrigin.hostname || publicSocketOrigin.username ||
      publicSocketOrigin.password || publicSocketOrigin.search ||
      publicSocketOrigin.hash || (publicSocketOrigin.pathname !== "/" && publicSocketOrigin.pathname !== "")) {
    throw new Error("RELAY_PUBLIC_WSS_URL must be a valid wss:// origin without a path, query or credentials.");
  }

  const pairings = new Map();
  const devices = new Map();
  const deviceSockets = new Map();
  const pending = new Map();
  const artifacts = new Map();
  const rateBuckets = new Map();

  const prune = () => {
    const time = now();
    for (const [key, value] of pairings) if (value.expiresAt <= time) pairings.delete(key);
    for (const [key, value] of rateBuckets) if (value.resetAt <= time) rateBuckets.delete(key);
    for (const [key, value] of artifacts) if (value.expiresAt <= time) artifacts.delete(key);
  };
  const rateLimit = (key, max, windowMs) => {
    prune();
    const time = now();
    let bucket = rateBuckets.get(key);
    if (!bucket || bucket.resetAt <= time) {
      bucket = { count: 0, resetAt: time + windowMs };
      rateBuckets.set(key, bucket);
    }
    bucket.count += 1;
    return bucket.count <= max;
  };
  const authorised = (request) => safeEqual(bearer(request), controlToken);

  const wsServer = new WebSocketServer({ noServer: true, maxPayload: MAX_BODY });
  const server = createServer(async (request, response) => {
    const url = new URL(request.url || "/", "http://relay.local");
    try {
      if (request.method === "GET" && url.pathname === "/health") {
        return sendJson(response, 200, { ok: true, service: "snapshots-test-bridge-relay" });
      }

      if (request.method === "POST" && url.pathname === "/v1/pairings") {
        if (!authorised(request)) return sendJson(response, 401, { error: "unauthorized" });
        const ip = request.socket.remoteAddress || "unknown";
        if (!rateLimit("pair-create:" + ip, 30, 60_000)) return sendJson(response, 429, { error: "rate_limited" });
        await readJson(request);
        let code;
        let codeHash;
        do {
          code = String(randomInt(0, 100_000_000)).padStart(8, "0");
          codeHash = digest(code);
        } while (pairings.has(codeHash));
        const expiresAt = now() + PAIR_TTL_MS;
        pairings.set(codeHash, { expiresAt });
        return sendJson(response, 201, { pairing_code: code, expires_at: expiresAt, expires_in_seconds: 300 });
      }

      if (request.method === "POST" && url.pathname === "/v1/pairings/exchange") {
        const ip = request.socket.remoteAddress || "unknown";
        if (!rateLimit("pair-exchange:" + ip, 10, 10 * 60_000)) return sendJson(response, 429, { error: "rate_limited" });
        const body = await readJson(request);
        const code = typeof body.code === "string" ? body.code : "";
        if (!/^\d{8}$/.test(code)) return sendJson(response, 400, { error: "invalid_pairing_code" });
        const codeHash = digest(code);
        const pairing = pairings.get(codeHash);
        if (!pairing || pairing.expiresAt <= now()) {
          pairings.delete(codeHash);
          return sendJson(response, 401, { error: "pairing_code_invalid_or_expired" });
        }
        pairings.delete(codeHash);
        const deviceId = randomUUID();
        const deviceToken = randomBytes(32).toString("base64url");
        const deviceExpiresAt = now() + DEVICE_TOKEN_TTL_MS;
        devices.set(deviceId, { tokenHash: digest(deviceToken), createdAt: now(), expiresAt: deviceExpiresAt, revoked: false });
        return sendJson(response, 201, {
          device_id: deviceId,
          device_token: deviceToken,
          expires_at: deviceExpiresAt,
          expires_in_seconds: DEVICE_TOKEN_TTL_MS / 1000,
          websocket_path: "/v1/device/socket/" + deviceId,
          websocket_url: publicWssUrl ? publicWssUrl.replace(/\/$/, "") + "/v1/device/socket/" + deviceId : null
        });
      }

      const artifactUploadMatch = request.method === "POST" && url.pathname.match(/^\/v1\/device\/artifacts\/([0-9a-f-]{36})$/i);
      if (artifactUploadMatch) {
        const deviceId = artifactUploadMatch[1];
        const device = devices.get(deviceId);
        if (!device || device.revoked || device.expiresAt <= now() ||
            !safeEqual(digest(bearer(request)), device.tokenHash)) {
          return sendJson(response, 401, { error: "device_unauthorized" });
        }
        if (request.headers["content-type"] !== "image/jpeg") {
          return sendJson(response, 415, { error: "jpeg_required" });
        }
        if (!rateLimit("artifact-upload:" + deviceId, 10, 60_000)) {
          return sendJson(response, 429, { error: "artifact_rate_limited" });
        }
        const bytes = await readBytes(request, MAX_ARTIFACT_BYTES);
        if (!bytes.length) return sendJson(response, 400, { error: "empty_artifact" });
        const ownedArtifacts = [...artifacts.entries()]
          .filter(([, artifact]) => artifact.deviceId === deviceId)
          .sort((a, b) => a[1].createdAt - b[1].createdAt);
        while (ownedArtifacts.length >= MAX_ARTIFACTS_PER_DEVICE) {
          const [oldestId] = ownedArtifacts.shift();
          artifacts.delete(oldestId);
        }
        if (artifacts.size >= MAX_ARTIFACTS_TOTAL) {
          const oldestGlobal = [...artifacts.entries()].sort((a, b) => a[1].createdAt - b[1].createdAt)[0];
          if (oldestGlobal) artifacts.delete(oldestGlobal[0]);
        }
        const artifactId = randomUUID();
        const expiresAt = now() + ARTIFACT_TTL_MS;
        artifacts.set(artifactId, { deviceId, bytes, contentType: "image/jpeg", createdAt: now(), expiresAt });
        return sendJson(response, 201, {
          artifact_id: artifactId,
          device_id: deviceId,
          content_type: "image/jpeg",
          bytes: bytes.length,
          expires_at: expiresAt,
          expires_in_seconds: ARTIFACT_TTL_MS / 1000
        });
      }

      const artifactDownloadMatch = request.method === "GET" && url.pathname.match(/^\/v1\/devices\/([0-9a-f-]{36})\/artifacts\/([0-9a-f-]{36})$/i);
      if (artifactDownloadMatch) {
        if (!authorised(request)) return sendJson(response, 401, { error: "unauthorized" });
        const [, deviceId, artifactId] = artifactDownloadMatch;
        const artifact = artifacts.get(artifactId);
        if (!artifact || artifact.deviceId !== deviceId || artifact.expiresAt <= now()) {
          artifacts.delete(artifactId);
          return sendJson(response, 404, { error: "artifact_not_found_or_expired" });
        }
        response.writeHead(200, {
          "content-type": artifact.contentType,
          "content-length": artifact.bytes.length,
          "cache-control": "no-store",
          "x-content-type-options": "nosniff"
        });
        return response.end(artifact.bytes);
      }

      if (request.method === "POST" && url.pathname === "/v1/commands") {
        if (!authorised(request)) return sendJson(response, 401, { error: "unauthorized" });
        const body = await readJson(request);
        const deviceId = typeof body.device_id === "string" ? body.device_id : "";
        const command = body.request;
        if (!deviceId || !command || typeof command !== "object" || Array.isArray(command)) {
          return sendJson(response, 400, { error: "invalid_request" });
        }
        if (typeof command.id !== "string" || command.id.length < 1 || command.id.length > 80 ||
            !ALLOWED_COMMANDS.has(command.command) ||
            !Number.isSafeInteger(command.expires_at) ||
            command.expires_at <= now() ||
            command.expires_at > now() + COMMAND_TTL_MAX_MS ||
            (command.args !== undefined && (!command.args || typeof command.args !== "object" || Array.isArray(command.args)))) {
          return sendJson(response, 400, { error: "command_rejected" });
        }
        const socket = deviceSockets.get(deviceId);
        if (!socket || socket.readyState !== WebSocket.OPEN) return sendJson(response, 409, { error: "device_offline" });
        const key = deviceId + ":" + command.id;
        if (pending.has(key)) return sendJson(response, 409, { error: "duplicate_request_id" });
        const outstanding = [...pending.keys()].filter((item) => item.startsWith(deviceId + ":")).length;
        if (outstanding >= MAX_PENDING) return sendJson(response, 429, { error: "too_many_pending_commands" });

        const result = await new Promise((resolve) => {
          const timer = setTimeout(() => {
            pending.delete(key);
            resolve({ status: 504, body: { error: "device_response_timeout" } });
          }, RESPONSE_TIMEOUT_MS);
          pending.set(key, {
            finish: (body) => {
              clearTimeout(timer);
              pending.delete(key);
              resolve({ status: 200, body });
            }
          });
          socket.send(JSON.stringify(command), (error) => {
            if (error) {
              clearTimeout(timer);
              pending.delete(key);
              resolve({ status: 502, body: { error: "device_send_failed" } });
            }
          });
        });
        return sendJson(response, result.status, result.body);
      }

      const revokeMatch = request.method === "POST" && url.pathname.match(/^\/v1\/devices\/([0-9a-f-]{36})\/revoke$/i);
      if (revokeMatch) {
        if (!authorised(request)) return sendJson(response, 401, { error: "unauthorized" });
        await readJson(request);
        const deviceId = revokeMatch[1];
        const record = devices.get(deviceId);
        if (!record) return sendJson(response, 404, { error: "device_not_found" });
        record.revoked = true;
        devices.delete(deviceId);
        for (const [artifactId, artifact] of artifacts) {
          if (artifact.deviceId === deviceId) artifacts.delete(artifactId);
        }
        const socket = deviceSockets.get(deviceId);
        if (socket) socket.close(4001, "Device access revoked");
        deviceSockets.delete(deviceId);
        for (const [key, item] of pending) {
          if (key.startsWith(deviceId + ":")) item.finish({ error: "device_revoked" });
        }
        return sendJson(response, 200, { ok: true, device_id: deviceId, revoked: true });
      }

      return sendJson(response, 404, { error: "not_found" });
    } catch (error) {
      return sendJson(response, error.status || 500, { error: error.status ? "bad_request" : "internal_error" });
    }
  });

  server.on("upgrade", (request, socket, head) => {
    const url = new URL(request.url || "/", "http://relay.local");
    const match = url.pathname.match(/^\/v1\/device\/socket\/([0-9a-f-]{36})$/i);
    const deviceId = match?.[1];
    const record = deviceId ? devices.get(deviceId) : null;
    const token = bearer(request);
    if (!record || record.revoked || record.expiresAt <= now() ||
        !safeEqual(digest(token), record.tokenHash)) {
      if (record && record.expiresAt <= now()) devices.delete(deviceId);
      socket.write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n");
      socket.destroy();
      return;
    }
    wsServer.handleUpgrade(request, socket, head, (webSocket) => {
      wsServer.emit("connection", webSocket, request, deviceId);
    });
  });

  wsServer.on("connection", (webSocket, _request, deviceId) => {
    const previous = deviceSockets.get(deviceId);
    if (previous && previous !== webSocket) previous.close(4002, "Replaced by a newer connection");
    deviceSockets.set(deviceId, webSocket);
    webSocket.on("message", (data, isBinary) => {
      if (isBinary || data.length > MAX_BODY) {
        webSocket.close(1003, "Text JSON responses only");
        return;
      }
      let response;
      try { response = JSON.parse(data.toString("utf8")); } catch { return; }
      if (!response || typeof response.id !== "string") return;
      const item = pending.get(deviceId + ":" + response.id);
      if (item) item.finish(response);
    });
    webSocket.on("close", () => {
      if (deviceSockets.get(deviceId) === webSocket) deviceSockets.delete(deviceId);
      for (const [key, item] of pending) {
        if (key.startsWith(deviceId + ":")) item.finish({ error: "device_disconnected" });
      }
    });
  });

  return {
    server,
    listen(port = 0, host = "127.0.0.1") {
      return new Promise((resolve, reject) => {
        server.once("error", reject);
        server.listen(port, host, () => {
          server.removeListener("error", reject);
          resolve(server.address());
        });
      });
    },
    close() {
      for (const socket of deviceSockets.values()) socket.close(1001, "Relay shutting down");
      wsServer.close();
      return new Promise((resolve) => server.close(() => resolve()));
    }
  };
}

if (process.argv[1] && new URL(import.meta.url).pathname === process.argv[1]) {
  const relay = createRelayServer();
  const port = Number(process.env.PORT || 8787);
  relay.listen(port, "0.0.0.0").then(() => {
    process.stdout.write("Snapshots test bridge relay listening on port " + port + "\n");
  }).catch((error) => {
    process.stderr.write(error.message + "\n");
    process.exitCode = 1;
  });
}
