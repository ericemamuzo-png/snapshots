const API = "https://api.browser-use.com/api/v4";

async function api(env, path, options = {}) {
  if (!env.BROWSER_USE_API_KEY) throw new Error("Browser provider is not configured.");
  const response = await fetch(API + path, {
    method: options.method || "GET",
    headers: {
      "X-Browser-Use-API-Key": env.BROWSER_USE_API_KEY,
      "Content-Type": "application/json",
    },
    ...(options.body ? { body: JSON.stringify(options.body) } : {}),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = typeof data.detail === "string" ? data.detail : "Browser provider request failed (" + response.status + ").";
    throw new Error(detail);
  }
  return data;
}

async function targetList(cdpUrl) {
  const base = new URL(cdpUrl);
  base.protocol = base.protocol === "wss:" || base.protocol === "https:" ? "https:" : "http:";
  base.pathname = "/json/list";
  const response = await fetch(base);
  if (!response.ok) throw new Error("Could not inspect the cloud browser tabs.");
  const targets = await response.json();
  const page = Array.isArray(targets) ? targets.find(item => item.type === "page" && item.webSocketDebuggerUrl) : null;
  if (!page) throw new Error("The cloud browser did not return a controllable page.");
  return page;
}

export async function createBrowserUseSession(env, width, height, scale, initialUrl) {
  const session = await api(env, "/browsers", {
    method: "POST",
    body: {
      timeout: 20,
      proxyCountryCode: null,
      browserScreenWidth: width,
      browserScreenHeight: height,
      allowResizing: true,
      enableRecording: false,
      metadata: { product: "snapshots" },
    },
  });
  try {
    if (!session.id || !session.cdpUrl || !session.liveUrl) throw new Error("Browser provider returned an incomplete session.");
    const page = await targetList(session.cdpUrl);
    const connection = await connectTarget(page.webSocketDebuggerUrl);
    try {
      await connection.send("Page.enable");
      await connection.send("Emulation.setDeviceMetricsOverride", {
        width, height, deviceScaleFactor: scale, mobile: width <= 600,
        screenWidth: width, screenHeight: height,
      });
      if (width <= 600) await connection.send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 1 });
      await connection.send("Page.navigate", { url: initialUrl });
      await new Promise(resolve => setTimeout(resolve, 1400));
    } finally {
      connection.socket.close();
    }
    return { sessionId: session.id, targetId: page.id, liveUrl: session.liveUrl, initialUrl };
  } catch (error) {
    await api(env, "/browsers/" + encodeURIComponent(session.id), { method: "PATCH", body: { action: "stop" } }).catch(() => {});
    throw error;
  }
}

export async function connectBrowserUseSession(env, sessionId, targetId, onEvent = null) {
  const session = await api(env, "/browsers/" + encodeURIComponent(sessionId));
  if (!["active","running"].includes(String(session.status || "").toLowerCase()) || !session.cdpUrl) throw new Error("Browser session is not available (provider status: " + String(session.status || "unknown") + "). Open the website again.");
  const page = await targetList(session.cdpUrl);
  if (targetId && page.id !== targetId) {
    const targets = await (async () => {
      const base = new URL(session.cdpUrl);
      base.protocol = base.protocol === "wss:" || base.protocol === "https:" ? "https:" : "http:";
      base.pathname = "/json/list";
      const response = await fetch(base);
      if (!response.ok) throw new Error("Could not inspect the cloud browser tabs.");
      return response.json();
    })();
    const selected = Array.isArray(targets) ? targets.find(item => item.id === targetId && item.type === "page" && item.webSocketDebuggerUrl) : null;
    if (!selected) throw new Error("The selected browser tab is no longer available.");
    return connectTarget(selected.webSocketDebuggerUrl, onEvent);
  }
  return connectTarget(page.webSocketDebuggerUrl, onEvent);
}

async function connectTarget(webSocketUrl, onEvent = null) {
  const endpoint = new URL(webSocketUrl);
  endpoint.protocol = endpoint.protocol === "wss:" ? "https:" : "http:";
  const response = await fetch(endpoint, { headers: { Upgrade: "websocket" } });
  if (!response.webSocket) throw new Error("Could not connect to the cloud browser control channel.");
  const socket = response.webSocket;
  socket.accept();
  let nextId = 0;
  const pending = new Map();
  socket.addEventListener("message", event => {
    let message;
    try { message = JSON.parse(String(event.data)); } catch { return; }
    if (!message.id) { onEvent?.(message); return; }
    if (!pending.has(message.id)) return;
    const item = pending.get(message.id);
    pending.delete(message.id);
    clearTimeout(item.timer);
    if (message.error) item.reject(new Error(message.error.message || "Browser command failed."));
    else item.resolve(message.result || {});
  });
  socket.addEventListener("close", () => {
    for (const item of pending.values()) {
      clearTimeout(item.timer);
      item.reject(new Error("Cloud browser connection closed."));
    }
    pending.clear();
  });
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++nextId;
    const timer = setTimeout(() => {
      pending.delete(id);
      reject(new Error("Browser command timed out: " + method));
    }, 20000);
    pending.set(id, { resolve, reject, timer });
    try { socket.send(JSON.stringify({ id, method, params })); }
    catch (error) { clearTimeout(timer); pending.delete(id); reject(error); }
  });
  return { socket, send };
}


export async function startBrowserUseLiveView(env, sessionId, targetId, width, height, scale, onFrame) {
  let connection;
  connection = await connectBrowserUseSession(env, sessionId, targetId, message => {
    if (message.method !== "Page.screencastFrame") return;
    const params = message.params || {};
    if (params.data) onFrame(params.data);
    if (params.sessionId) connection?.send("Page.screencastFrameAck", { sessionId: params.sessionId }).catch(() => {});
  });
  try {
    await connection.send("Page.enable");
    await connection.send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 1 });
    const effectiveScale = Math.min(scale, 4096 / width, 4096 / height);
    await connection.send("Page.startScreencast", {
      format: "jpeg",
      quality: 92,
      maxWidth: Math.max(320, Math.floor(width * effectiveScale)),
      maxHeight: Math.max(320, Math.floor(height * effectiveScale)),
      everyNthFrame: 1,
    });
    return connection;
  } catch (error) {
    try { connection.socket.close(); } catch {}
    throw error;
  }
}

export async function stopBrowserUseSession(env, sessionId) {
  if (typeof sessionId !== "string" || !/^[0-9a-f-]{36}$/i.test(sessionId)) throw new Error("Invalid browser session.");
  await api(env, "/browsers/" + encodeURIComponent(sessionId), { method: "PATCH", body: { action: "stop" } });
}


export async function streamBrowserUseRecording(env, sessionId, targetId, width, height, scale, duration, autoScroll, onFrame) {
  let connection;
  try {
    connection = await connectBrowserUseSession(env, sessionId, targetId, message => {
      if (message.method !== "Page.screencastFrame") return;
      const params = message.params || {};
      if (params.data) onFrame(params.data);
      if (params.sessionId) connection?.send("Page.screencastFrameAck", { sessionId: params.sessionId }).catch(() => {});
    });
    await connection.send("Page.enable");
    const effectiveScale = Math.min(scale, 4096 / width, 4096 / height);
    await connection.send("Page.startScreencast", {
      format: "jpeg",
      quality: 85,
      maxWidth: Math.max(320, Math.floor(width * effectiveScale)),
      maxHeight: Math.max(320, Math.floor(height * effectiveScale)),
      everyNthFrame: 1,
    });
    const durationMs = duration * 1000;
    if (autoScroll) {
      const expression = `(() => {
        const root = document.scrollingElement || document.documentElement;
        for (const el of [document.documentElement, document.body, root]) {
          if (!el) continue;
          el.style.setProperty("scroll-behavior", "auto", "important");
          el.style.setProperty("scroll-snap-type", "none", "important");
          el.style.setProperty("overflow-anchor", "none", "important");
        }
        const startScroll = Math.max(0, root.scrollTop || window.scrollY || 0);
        const maxScroll = Math.max(startScroll, root.scrollHeight - window.innerHeight);
        const distance = maxScroll - startScroll;
        const startedAt = performance.now();
        function step(now) {
          const progress = Math.min(1, Math.max(0, (now - startedAt) / ${durationMs}));
          root.scrollTop = startScroll + distance * progress;
          if (progress < 1) requestAnimationFrame(step);
        }
        requestAnimationFrame(step);
        return { startScroll, maxScroll };
      })()`;
      await connection.send("Runtime.evaluate", { expression, returnByValue: true });
    }
    await new Promise(resolve => setTimeout(resolve, durationMs));
    await connection.send("Page.stopScreencast").catch(() => {});
  } finally {
    try { connection?.socket.close(); } catch {}
  }
}
