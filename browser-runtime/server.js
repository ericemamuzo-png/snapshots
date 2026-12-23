import http from "node:http";
import { spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdir, readFile, rm } from "node:fs/promises";
import { existsSync } from "node:fs";
import path from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { chromium } from "playwright";
import { WebSocketServer, WebSocket } from "ws";

const PORT = Number(process.env.PORT || 8788);
const TOKEN = process.env.RUNTIME_API_TOKEN || "";
const ROOT = process.env.SESSION_ROOT || "/tmp/snapshots-sessions";
const MAX_SESSIONS = Math.max(1, Number(process.env.MAX_SESSIONS || 2));
const sessions = new Map();
let displayCursor = 100;

await mkdir(ROOT, { recursive: true });

function sendJson(res, status, value, headers = {}) {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers });
  res.end(JSON.stringify(value));
}
function readBody(req, limit = 1024 * 1024) {
  return new Promise((resolve, reject) => {
    let body = "";
    req.on("data", chunk => {
      body += chunk;
      if (body.length > limit) { reject(new Error("Request body too large.")); req.destroy(); }
    });
    req.on("end", () => {
      try { resolve(body ? JSON.parse(body) : {}); }
      catch { reject(new Error("Invalid JSON body.")); }
    });
    req.on("error", reject);
  });
}
function authorized(req, url) {
  const header = req.headers.authorization || "";
  const queryToken = url.searchParams.get("token") || "";
  return Boolean(TOKEN) && (header === "Bearer " + TOKEN || queryToken === TOKEN);
}
function validUrl(value) {
  let url;
  try { url = new URL(value); } catch { throw new Error("A valid website URL is required."); }
  if (!["http:", "https:"].includes(url.protocol) || url.username || url.password) throw new Error("Only credential-free HTTP and HTTPS URLs are supported.");
  const host = url.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host === "::1" ||
      /^(10\.|127\.|169\.254\.|192\.168\.)/.test(host) ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(host) || /^100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\./.test(host) ||
      host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:")) {
    throw new Error("Private and local network addresses are not allowed.");
  }
  return url;
}
function sessionOrThrow(id) {
  const session = sessions.get(id);
  if (!session || session.closed) throw new Error("Browser session not found or already closed.");
  return session;
}
function startXvfb(display, width, height) {
  const proc = spawn("Xvfb", [display, "-screen", "0", width + "x" + height + "x24", "-nolisten", "tcp", "-ac"], { stdio: "ignore" });
  return proc;
}
function parseJpegs(buffer, onFrame) {
  let data = buffer;
  while (data.length > 4) {
    const start = data.indexOf(Buffer.from([0xff, 0xd8]));
    if (start < 0) return Buffer.alloc(0);
    const end = data.indexOf(Buffer.from([0xff, 0xd9]), start + 2);
    if (end < 0) return data.subarray(start);
    onFrame(data.subarray(start, end + 2));
    data = data.subarray(end + 2);
  }
  return data;
}
function startLiveStream(session) {
  const args = ["-hide_banner", "-loglevel", "error", "-f", "x11grab", "-framerate", "15",
    "-video_size", session.width + "x" + session.height, "-i", session.display + ".0",
    "-an", "-q:v", "6", "-f", "image2pipe", "-vcodec", "mjpeg", "pipe:1"];
  const proc = spawn("ffmpeg", args, { stdio: ["ignore", "pipe", "ignore"] });
  session.liveProcess = proc;
  let pending = Buffer.alloc(0);
  proc.stdout.on("data", chunk => {
    pending = parseJpegs(Buffer.concat([pending, chunk]), frame => {
      for (const socket of session.liveSockets) if (socket.readyState === WebSocket.OPEN && socket.bufferedAmount < 2 * 1024 * 1024) socket.send(frame);
    });
    if (pending.length > 8 * 1024 * 1024) pending = Buffer.alloc(0);
  });
  proc.on("exit", () => { if (session.liveProcess === proc) session.liveProcess = null; });
}
async function createSession(body) {
  if (sessions.size >= MAX_SESSIONS) throw new Error("The browser runtime is at its current session limit.");
  const url = validUrl(body.url || "about:blank");
  const width = Number(body.width || 1280), height = Number(body.height || 800);
  if (!Number.isInteger(width) || width < 320 || width > 1920 || !Number.isInteger(height) || height < 320 || height > 1200) {
    throw new Error("Viewport dimensions are outside the allowed range.");
  }
  const id = randomUUID();
  const displayNumber = displayCursor++;
  const display = ":" + displayNumber;
  const directory = path.join(ROOT, id);
  await mkdir(directory, { recursive: true });
  const xvfb = startXvfb(display, width, height);
  const session = { id, display, width, height, directory, xvfb, browser: null, page: null, cdp: null, liveProcess: null, recordProcess: null, recordingPath: path.join(directory, "recording.mp4"), liveSockets: new Set(), createdAt: Date.now(), closed: false };
  sessions.set(id, session);
  try {
    await delay(500);
    session.browser = await chromium.launch({
      headless: false,
      env: { ...process.env, DISPLAY: display },
      args: ["--no-sandbox", "--disable-dev-shm-usage", "--disable-gpu", "--disable-background-timer-throttling", "--disable-renderer-backgrounding", "--window-size=" + width + "," + height, "--app=about:blank"],
    });
    const context = await session.browser.newContext({ viewport: { width, height }, deviceScaleFactor: 1, ignoreHTTPSErrors: false });
    session.page = await context.newPage();
    session.cdp = await context.newCDPSession(session.page);
    await session.cdp.send("Page.enable");
    await session.cdp.send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 1, mobile: width <= 600 });
    await session.page.goto(url.toString(), { waitUntil: "domcontentloaded", timeout: 45000 }).catch(error => {
      if (!session.page.isClosed()) session.navigationError = String(error.message || error);
    });
    startLiveStream(session);
    return { id, width, height, status: "ready", livePath: "/live/" + id, currentUrl: session.page.url() };
  } catch (error) {
    await closeSession(id).catch(() => {});
    throw error;
  }
}
async function startRecording(session, body = {}) {
  if (session.recordProcess) throw new Error("Recording is already active.");
  const fps = Math.min(60, Math.max(15, Number(body.fps || 30)));
  const bitrate = typeof body.bitrate === "string" && /^\d{1,2}M$/.test(body.bitrate) ? body.bitrate : "6M";
  const args = ["-y", "-hide_banner", "-loglevel", "error", "-f", "x11grab", "-framerate", String(fps),
    "-video_size", session.width + "x" + session.height, "-i", session.display + ".0",
    "-an", "-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency",
    "-b:v", bitrate, "-pix_fmt", "yuv420p", "-movflags", "+faststart", session.recordingPath];
  const proc = spawn("ffmpeg", args, { stdio: ["ignore", "ignore", "pipe"] });
  session.recordProcess = proc;
  let stderr = "";
  proc.stderr.on("data", chunk => { stderr = (stderr + chunk.toString()).slice(-3000); });
  await delay(350);
  if (proc.exitCode !== null) { session.recordProcess = null; throw new Error("FFmpeg could not start recording: " + stderr); }
  session.recordStartedAt = Date.now();
  return { recording: true, fps, bitrate };
}
async function stopRecording(session) {
  const proc = session.recordProcess;
  if (!proc) throw new Error("There is no active recording.");
  const finished = new Promise((resolve, reject) => {
    proc.once("exit", code => code === 0 ? resolve() : reject(new Error("FFmpeg exited with code " + code)));
    proc.once("error", reject);
  });
  proc.kill("SIGINT");
  await Promise.race([finished, delay(15000).then(() => { throw new Error("Timed out finalizing the MP4 recording."); })]);
  session.recordProcess = null;
  const bytes = await readFile(session.recordingPath);
  if (!bytes.length) throw new Error("The MP4 recording is empty.");
  return bytes;
}
async function closeSession(id) {
  const session = sessions.get(id);
  if (!session) return;
  session.closed = true;
  try { session.liveProcess?.kill("SIGTERM"); } catch {}
  try { if (session.recordProcess) { session.recordProcess.kill("SIGINT"); await delay(300); } } catch {}
  for (const socket of session.liveSockets) { try { socket.close(1001, "Browser session closed"); } catch {} }
  try { await session.browser?.close(); } catch {}
  try { session.xvfb?.kill("SIGTERM"); } catch {}
  sessions.delete(id);
  await rm(session.directory, { recursive: true, force: true }).catch(() => {});
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, "http://runtime.local");
  if (req.method === "GET" && url.pathname === "/health") return sendJson(res, 200, { service: "snapshots-browser-runtime", status: "ready", sessions: sessions.size, maxSessions: MAX_SESSIONS });
  if (!authorized(req, url)) return sendJson(res, 401, { error: "Unauthorized." });
  try {
    if (req.method === "POST" && url.pathname === "/sessions") return sendJson(res, 201, await createSession(await readBody(req)));
    const match = url.pathname.match(/^\/sessions\/([0-9a-f-]+)(?:\/(.*))?$/i);
    if (!match) return sendJson(res, 404, { error: "Not found." });
    const [, id, action = ""] = match;
    const session = sessionOrThrow(id);
    if (req.method === "GET" && !action) return sendJson(res, 200, { id, status: "ready", width: session.width, height: session.height, currentUrl: session.page.url(), recording: Boolean(session.recordProcess) });
    if (req.method === "POST" && action === "navigate") {
      const body = await readBody(req), target = validUrl(body.url);
      await session.page.goto(target.toString(), { waitUntil: "domcontentloaded", timeout: 45000 });
      return sendJson(res, 200, { navigated: true, currentUrl: session.page.url() });
    }
    if (req.method === "GET" && action === "screenshot") {
      const image = await session.page.screenshot({ type: "png", fullPage: url.searchParams.get("fullPage") === "true", animations: "disabled" });
      res.writeHead(200, { "content-type": "image/png", "content-length": image.length, "cache-control": "no-store" }); return res.end(image);
    }
    if (req.method === "POST" && action === "record/start") return sendJson(res, 200, await startRecording(session, await readBody(req)));
    if (req.method === "POST" && action === "record/stop") {
      const mp4 = await stopRecording(session);
      res.writeHead(200, { "content-type": "video/mp4", "content-length": mp4.length, "content-disposition": 'attachment; filename="snapshots-recording.mp4"', "cache-control": "no-store" }); return res.end(mp4);
    }
    if (req.method === "DELETE" && !action) { await closeSession(id); return sendJson(res, 200, { closed: true }); }
    return sendJson(res, 404, { error: "Not found." });
  } catch (error) {
    return sendJson(res, 400, { error: String(error?.message || error).slice(0, 500) });
  }
});

const sockets = new WebSocketServer({ noServer: true, maxPayload: 1024 * 1024 });
server.on("upgrade", (req, socket, head) => {
  const url = new URL(req.url, "http://runtime.local");
  if (!url.pathname.startsWith("/live/") || !authorized(req, url)) { socket.write("HTTP/1.1 401 Unauthorized\r\n\r\n"); socket.destroy(); return; }
  const id = url.pathname.split("/")[2];
  const session = sessions.get(id);
  if (!session || session.closed) { socket.write("HTTP/1.1 404 Not Found\r\n\r\n"); socket.destroy(); return; }
  sockets.handleUpgrade(req, socket, head, ws => {
    session.liveSockets.add(ws);
    ws.on("close", () => session.liveSockets.delete(ws));
    ws.on("message", async raw => {
      try {
        const message = JSON.parse(String(raw));
        if (message.type === "navigate") {
          const target = validUrl(message.url);
          await session.page.goto(target.toString(), { waitUntil: "domcontentloaded", timeout: 45000 });
        } else if (message.type === "text") {
          await session.page.keyboard.insertText(String(message.text || "").slice(0, 4000));
        } else if (message.type === "key") {
          const key = String(message.key || "").slice(0, 40);
          if (message.action === "up") await session.page.keyboard.up(key);
          else await session.page.keyboard.down(key);
        } else if (message.type === "mouse") {
          const x = Math.max(0, Math.min(session.width, Number(message.x) || 0));
          const y = Math.max(0, Math.min(session.height, Number(message.y) || 0));
          const button = ["left", "middle", "right"].includes(message.button) ? message.button : "left";
          if (message.action === "down") await session.page.mouse.down({ button });
          else if (message.action === "up") await session.page.mouse.up({ button });
          else await session.page.mouse.move(x, y);
          if (message.action === "click") await session.page.mouse.click(x, y, { button, clickCount: Math.min(2, Math.max(1, Number(message.clickCount) || 1)) });
        } else if (message.type === "wheel") {
          await session.page.mouse.move(Number(message.x) || 0, Number(message.y) || 0);
          await session.page.mouse.wheel(Number(message.deltaX) || 0, Number(message.deltaY) || 0);
        }
      } catch (error) {
        if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ type: "input-error", message: String(error?.message || error).slice(0, 200) }));
      }
    });
  });
});

server.listen(PORT, "0.0.0.0", () => {
  if (!TOKEN) console.error("WARNING: RUNTIME_API_TOKEN is unset; all protected requests will be rejected.");
  console.log("Snapshots browser runtime listening on port " + PORT);
});

async function shutdown() {
  for (const id of [...sessions.keys()]) await closeSession(id);
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(1), 5000).unref();
}
process.on("SIGTERM", shutdown);
process.on("SIGINT", shutdown);
