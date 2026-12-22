const API = "https://api.browser-use.com/api/v4";

async function api(env, path, options = {}) {
  if (!env.BROWSER_USE_API_KEY) throw new Error("Browser Use is not configured on this deployment.");
  const response = await fetch(API + path, {
    method: options.method || "GET",
    headers: {
      "X-Browser-Use-API-Key": env.BROWSER_USE_API_KEY,
      "Content-Type": "application/json",
    },
    ...(options.body !== undefined ? { body: JSON.stringify(options.body) } : {}),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const detail = typeof data.detail === "string" ? data.detail
      : typeof data.message === "string" ? data.message
      : "Browser Use returned HTTP " + response.status + ".";
    throw new Error("Browser provider: " + detail);
  }
  return data;
}

function discoveryUrl(cdpUrl) {
  const url = new URL(cdpUrl);
  url.protocol = "https:";
  url.pathname = "/json/list";
  url.hash = "";
  return url;
}

async function getPageTarget(cdpUrl, targetId = null) {
  const response = await fetch(discoveryUrl(cdpUrl));
  if (!response.ok) throw new Error("Browser Use tab discovery failed (HTTP " + response.status + ").");
  const targets = await response.json();
  if (!Array.isArray(targets)) throw new Error("Browser Use returned an invalid tab list.");
  const page = targets.find(item => item.type === "page" && item.webSocketDebuggerUrl && (!targetId || item.id === targetId));
  if (!page) throw new Error(targetId ? "The selected browser tab is no longer available." : "Browser Use did not provide a controllable page tab.");
  return page;
}

async function connectTarget(webSocketDebuggerUrl, onEvent = null) {
  const endpoint = new URL(webSocketDebuggerUrl);
  endpoint.protocol = "https:";
  const response = await fetch(endpoint, { headers: { Upgrade: "websocket" } });
  if (!response.webSocket) {
    let detail = "";
    try { detail = (await response.text()).slice(0, 300); } catch {}
    throw new Error("Browser control connection failed (HTTP " + response.status + ")." + (detail ? " " + detail : ""));
  }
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
      item.reject(new Error("Browser control connection closed."));
    }
    pending.clear();
  });
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = ++nextId;
    const timer = setTimeout(() => {
      pending.delete(id);
      reject(new Error("Browser command timed out: " + method));
    }, 15000);
    pending.set(id, { resolve, reject, timer });
    try { socket.send(JSON.stringify({ id, method, params })); }
    catch (error) {
      clearTimeout(timer);
      pending.delete(id);
      reject(error);
    }
  });
  return { socket, send };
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
      metadata: { product: "snapshots", workflow: "interactive" },
    },
  });
  try {
    if (!session.id || !session.cdpUrl || !session.liveUrl) {
      throw new Error("Browser Use did not return the required session, control and live-view addresses. Check that the API key has full access.");
    }
    const page = await getPageTarget(session.cdpUrl);
    const connection = await connectTarget(page.webSocketDebuggerUrl);
    try {
      await connection.send("Page.enable");
      await connection.send("Emulation.setDeviceMetricsOverride", {
        width, height, deviceScaleFactor: scale, mobile: width <= 600,
        screenWidth: width, screenHeight: height,
      });
      if (width <= 600) {
        await connection.send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 1 });
      }
      await connection.send("Page.navigate", { url: initialUrl });
      await new Promise(resolve => setTimeout(resolve, 1200));
    } finally {
      try { connection.socket.close(); } catch {}
    }
    return { sessionId: session.id, targetId: page.id, liveUrl: session.liveUrl, initialUrl };
  } catch (error) {
    await stopBrowserUseSession(env, session.id).catch(() => {});
    throw error;
  }
}

export async function connectBrowserUseSession(env, sessionId, targetId, onEvent = null) {
  if (typeof sessionId !== "string" || !/^[0-9a-f-]{36}$/i.test(sessionId)) throw new Error("Invalid browser session.");
  const session = await api(env, "/browsers/" + encodeURIComponent(sessionId));
  if (!["active", "running"].includes(String(session.status || "").toLowerCase()) || !session.cdpUrl) {
    throw new Error("Browser session is not active (provider status: " + String(session.status || "unknown") + "). Open the website again.");
  }
  const page = await getPageTarget(session.cdpUrl, targetId);
  return connectTarget(page.webSocketDebuggerUrl, onEvent);
}

export async function captureBrowserUsePage(env, sessionId, targetId, width, height, scale, fullPage = false) {
  const connection = await connectBrowserUseSession(env, sessionId, targetId);
  try {
    await connection.send("Page.enable");
    await connection.send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });
    const params = { format: "png", fromSurface: true, captureBeyondViewport: fullPage };
    if (fullPage) {
      const metrics = await connection.send("Page.getLayoutMetrics");
      const size = metrics.cssContentSize || metrics.contentSize;
      if (size?.width && size?.height) params.clip = { x: 0, y: 0, width: size.width, height: size.height, scale: 1 };
    }
    const shot = await connection.send("Page.captureScreenshot", params);
    if (!shot.data) throw new Error("Browser Use returned an empty screenshot.");
    const raw = atob(shot.data);
    const bytes = new Uint8Array(raw.length);
    for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
    return bytes;
  } finally {
    try { connection.socket.close(); } catch {}
  }
}

export async function stopBrowserUseSession(env, sessionId) {
  if (typeof sessionId !== "string" || !/^[0-9a-f-]{36}$/i.test(sessionId)) throw new Error("Invalid browser session.");
  await api(env, "/browsers/" + encodeURIComponent(sessionId), {
    method: "PATCH",
    body: { action: "stop" },
  });
}

export async function captureBrowserUseStandalone(env, url, width, height, scale, fullPage = false) {
  const session = await api(env, "/browsers", {
    method: "POST",
    body: {
      timeout: 5,
      proxyCountryCode: null,
      browserScreenWidth: width,
      browserScreenHeight: height,
      allowResizing: true,
      enableRecording: false,
      metadata: { product: "snapshots", workflow: "single-capture" },
    },
  });
  try {
    if (!session.id || !session.cdpUrl) throw new Error("Browser Use did not return a controllable browser session.");
    const page = await getPageTarget(session.cdpUrl);
    const connection = await connectTarget(page.webSocketDebuggerUrl);
    try {
      await connection.send("Page.enable");
      await connection.send("Emulation.setDeviceMetricsOverride", {
        width, height, deviceScaleFactor: scale, mobile: width <= 600,
        screenWidth: width, screenHeight: height,
      });
      if (width <= 600) await connection.send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 1 });
      await connection.send("Page.navigate", { url: url.toString() });
      await new Promise(resolve => setTimeout(resolve, 1500));
      const params = { format: "png", fromSurface: true, captureBeyondViewport: fullPage };
      if (fullPage) {
        const metrics = await connection.send("Page.getLayoutMetrics");
        const size = metrics.cssContentSize || metrics.contentSize;
        if (size?.width && size?.height) params.clip = { x: 0, y: 0, width: size.width, height: size.height, scale: 1 };
      }
      const shot = await connection.send("Page.captureScreenshot", params);
      if (!shot.data) throw new Error("Browser Use returned an empty screenshot.");
      const raw = atob(shot.data);
      const bytes = new Uint8Array(raw.length);
      for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
      return bytes;
    } finally {
      try { connection.socket.close(); } catch {}
    }
  } finally {
    await stopBrowserUseSession(env, session.id).catch(() => {});
  }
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
    await connection.send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });
    const effectiveScale = Math.min(scale, 4096 / width, 4096 / height);
    await connection.send("Page.startScreencast", {
      format: "jpeg",
      quality: 78,
      maxWidth: Math.max(320, Math.floor(width * effectiveScale)),
      maxHeight: Math.max(320, Math.floor(height * effectiveScale)),
      everyNthFrame: 1,
    });
    const durationMs = duration * 1000;
    let nativeScrollCompleted = false;
    if (autoScroll) {
      const metrics = await connection.send("Runtime.evaluate", {
        expression: `(() => {
          const root = document.scrollingElement || document.documentElement;
          const all = Array.from(document.querySelectorAll("*"));
          const candidates = [{ element: root, index: -1, isRoot: true }];
          all.forEach((element, index) => candidates.push({ element, index, isRoot: false }));
          const usable = candidates.map(item => {
            const el = item.element;
            const style = getComputedStyle(el);
            const rect = el.getBoundingClientRect();
            const max = Math.max(0, el.scrollHeight - el.clientHeight);
            const overflow = /(auto|scroll|overlay)/.test(style.overflowY);
            const visible = rect.width > 2 && rect.height > 2 &&
              rect.bottom > 0 && rect.top < window.innerHeight &&
              rect.right > 0 && rect.left < window.innerWidth;
            return { ...item, max, rect, visible, overflow };
          }).filter(item => item.max > 2 && item.visible && (item.isRoot || item.overflow));
          usable.sort((a, b) => {
            if (a.isRoot !== b.isRoot && Math.abs(a.max - b.max) < 80) return a.isRoot ? -1 : 1;
            return b.max - a.max;
          });
          const chosen = usable[0];
          if (!chosen) return {
            found: false, viewportWidth: window.innerWidth,
            viewportHeight: window.innerHeight, pageHeight: root.scrollHeight
          };
          const el = chosen.element;
          return {
            found: true, index: chosen.index, isRoot: chosen.isRoot,
            startScroll: el.scrollTop || (chosen.isRoot ? window.scrollY : 0) || 0,
            distance: Math.max(0, chosen.max - (el.scrollTop || 0)),
            x: Math.max(1, Math.min(window.innerWidth - 1, Math.floor(chosen.rect.left + chosen.rect.width / 2))),
            y: Math.max(1, Math.min(window.innerHeight - 1, Math.floor(chosen.rect.top + Math.min(chosen.rect.height * 0.55, chosen.rect.height - 2)))),
            viewportWidth: window.innerWidth, viewportHeight: window.innerHeight,
            elementTag: el.tagName, elementId: el.id || "",
            elementClass: typeof el.className === "string" ? el.className.slice(0, 80) : ""
          };
        })()`,
        returnByValue: true
      });
      const page = metrics.result?.value || metrics.result?.result?.value || {};
      const distance = Math.max(0, Number(page.distance) || 0);
      if (!page.found || distance <= 2) {
        throw new Error("Automatic scrolling found no scrollable area with remaining content. Try a page with more content below the current position.");
      }
      const speed = Math.max(120, Math.min(2400, Math.round(distance / Math.max(1, duration))));
      await connection.send("Input.synthesizeScrollGesture", {
        x: Number(page.x) || Math.max(1, Math.floor((Number(page.viewportWidth) || width) / 2)),
        y: Number(page.y) || Math.max(1, Math.floor((Number(page.viewportHeight) || height) * 0.65)),
        yDistance: -distance,
        speed,
        gestureSourceType: "touch",
        preventFling: true
      });
      const after = await connection.send("Runtime.evaluate", {
        expression: `(() => {
          const root = document.scrollingElement || document.documentElement;
          const target = ${page.isRoot ? "true" : "false"} ? root : Array.from(document.querySelectorAll("*"))[${Number(page.index)}];
          return { scrollTop: target ? (target.scrollTop || 0) : (root.scrollTop || window.scrollY || 0) };
        })()`,
        returnByValue: true
      });
      const afterPage = after.result?.value || after.result?.result?.value || {};
      if (Number(afterPage.scrollTop) <= Number(page.startScroll || 0) + 2) {
        throw new Error("Automatic scrolling did not move the selected scroll area (" + String(page.elementTag || "page") + ").");
      }
      nativeScrollCompleted = true;
    }
    if (!nativeScrollCompleted) await new Promise(resolve => setTimeout(resolve, durationMs));
    await connection.send("Page.stopScreencast").catch(() => {});
  } finally {
    try { connection?.socket.close(); } catch {}
  }
}
