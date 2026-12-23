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
  const send = (method, params = {}, timeoutMs = 15000) => new Promise((resolve, reject) => {
    const id = ++nextId;
    const timer = setTimeout(() => {
      pending.delete(id);
      reject(new Error("Browser command timed out: " + method));
    }, timeoutMs);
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

export async function streamBrowserUseRecording(env, sessionId, targetId, width, height, scale, duration, autoScroll, scrollSpeed, onFrame) {
  let connection;
  let frameDelivery=Promise.resolve();
  try {
    connection = await connectBrowserUseSession(env, sessionId, targetId, message => {
      if (message.method !== "Page.screencastFrame") return;
      const params = message.params || {};
      const acknowledge=()=>params.sessionId?connection?.send("Page.screencastFrameAck",{sessionId:params.sessionId}).catch(()=>{}):undefined;
      const captureTimestamp=Number.isFinite(params.metadata?.timestamp)?params.metadata.timestamp:null;
      if(params.data) frameDelivery=frameDelivery.then(()=>onFrame(params.data,captureTimestamp)).then(acknowledge,()=>{try{connection?.socket.close();}catch{}});
      else acknowledge();
    });
    await connection.send("Page.enable");
    await connection.send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });
    const effectiveScale = Math.min(scale, 1600 / width, 1200 / height);
    await connection.send("Page.startScreencast", {
      format: "jpeg",
      quality: 60,
      maxWidth: Math.max(320, Math.floor(width * effectiveScale)),
      maxHeight: Math.max(320, Math.floor(height * effectiveScale)),
      everyNthFrame: 1,
    });
    const durationMs = duration * 1000;
    let scrollCompleted = false;
    if (autoScroll) {
      const scrollResult = await connection.send("Runtime.evaluate", {
        expression: `(async () => {
          const html = document.documentElement;
          const body = document.body;
          const docRoot = document.scrollingElement || html;
          const getTop = el => el === docRoot || el === html || el === body
            ? (window.scrollY || docRoot.scrollTop || html.scrollTop || body?.scrollTop || 0)
            : el.scrollTop;
          const setTop = (el, value) => {
            if (el === docRoot || el === html || el === body) {
              window.scrollTo(0, value);
              if (docRoot) docRoot.scrollTop = value;
            } else el.scrollTop = value;
          };
          const describe = el => ({
            tag: el.tagName, id: el.id || "",
            className: typeof el.className === "string" ? el.className.slice(0, 100) : "",
            clientHeight: el.clientHeight, scrollHeight: el.scrollHeight
          });
          const candidates = [];
          const add = el => {
            if (!el || candidates.some(c => c.el === el)) return;
            const rect = el.getBoundingClientRect();
            const max = Math.max(0, el.scrollHeight - el.clientHeight);
            const vh = Math.max(0, Math.min(rect.bottom, innerHeight) - Math.max(rect.top, 0));
            const vw = Math.max(0, Math.min(rect.right, innerWidth) - Math.max(rect.left, 0));
            if (max > 8 && vh > 20 && vw > 20) candidates.push({ el, max, area: vh * vw, root: el === docRoot || el === html || el === body });
          };
          add(docRoot); add(html); add(body);
          for (const el of document.querySelectorAll("*")) {
            if (/(auto|scroll|overlay)/.test(getComputedStyle(el).overflowY)) add(el);
          }
          candidates.sort((a, b) => b.max * Math.sqrt(b.area) - a.max * Math.sqrt(a.area));
          if (!candidates.length) return { ok: false, reason: "No visible scrollable element has remaining content." };
          let chosen = null;
          for (const candidate of candidates) {
            const el = candidate.el, start = getTop(el);
            setTop(el, Math.min(candidate.max, start + 48));
            await new Promise(resolve => setTimeout(resolve, 90));
            const moved = getTop(el) > start + 1;
            setTop(el, start);
            await new Promise(resolve => requestAnimationFrame(resolve));
            if (moved) { chosen = { ...candidate, start }; break; }
          }
          if (!chosen) return {
            ok: false,
            reason: "Scrollable elements were found, but none accepted a programmatic scroll.",
            candidates: candidates.slice(0, 5).map(c => ({ ...describe(c.el), max: c.max, root: c.root }))
          };

          const el = chosen.el, startTop = getTop(el);
          const save = node => ({
            value: node.style.getPropertyValue("scroll-behavior"),
            priority: node.style.getPropertyPriority("scroll-behavior")
          });
          const restore = (node, saved) => saved.value
            ? node.style.setProperty("scroll-behavior", saved.value, saved.priority)
            : node.style.removeProperty("scroll-behavior");
          const savedEl = save(el), savedHtml = save(html), savedBody = body ? save(body) : null;
          el.style.setProperty("scroll-behavior", "auto", "important");
          html.style.setProperty("scroll-behavior", "auto", "important");
          body?.style.setProperty("scroll-behavior", "auto", "important");

          const scrollStepPx = 2;
          const scrollStepsPerSecond = ${scrollSpeed};
          let stableBottomChecks = 0, scrollTimedOut = false;
          let lastFrameAt = performance.now(), stepAccumulator = 0;
          const scrollStartedAt = lastFrameAt;
          while (stableBottomChecks < 4) {
            if (performance.now() - scrollStartedAt > 180000) { scrollTimedOut = true; break; }
            await new Promise(resolve => requestAnimationFrame(resolve));
            const frameAt = performance.now();
            stepAccumulator += (frameAt - lastFrameAt) * scrollStepsPerSecond / 1000;
            lastFrameAt = frameAt;
            const stepsDue = Math.floor(stepAccumulator);
            let movedThisFrame = false;
            if (stepsDue > 0) {
              stepAccumulator -= stepsDue;
              let currentTop = getTop(el);
              for (let step = 0; step < stepsDue; step++) {
                const maxNow = Math.max(0, el.scrollHeight - el.clientHeight);
                if (currentTop >= maxNow - 1) break;
                currentTop = Math.min(maxNow, currentTop + scrollStepPx);
                setTop(el, currentTop);
                movedThisFrame = true;
              }
            }
            if (movedThisFrame) {
              stableBottomChecks = 0;
            } else {
              const maxNow = Math.max(0, el.scrollHeight - el.clientHeight);
              if (getTop(el) >= maxNow - 1) {
                const refreshedMax = Math.max(0, el.scrollHeight - el.clientHeight);
                if (refreshedMax <= getTop(el) + 1) stableBottomChecks++;
                else stableBottomChecks = 0;
              } else stableBottomChecks = 0;
            }
          }
          const finalMax = Math.max(0, el.scrollHeight - el.clientHeight);
          setTop(el, finalMax);
          await new Promise(resolve => setTimeout(resolve, 150));
          restore(el, savedEl); restore(html, savedHtml);
          if (body && savedBody) restore(body, savedBody);
          if (scrollTimedOut) throw new Error("Automatic scrolling stopped after the two-minute safety limit.");
          const endTop = getTop(el);
          return { ok: endTop > startTop + 2, element: describe(el), startTop, endTop, maxScroll: finalMax, moved: endTop - startTop };
        })()`,
        awaitPromise: true,
        returnByValue: true,
        userGesture: true
      }, autoScroll ? 190000 : durationMs + 10000);
      const result = scrollResult.result?.value || scrollResult.result?.result?.value || {};
      if (!result.ok) throw new Error("Automatic scrolling could not move the page. " + String(result.reason || "No scroll progress was recorded."));
      scrollCompleted = true;
    }
    if (!scrollCompleted) await new Promise(resolve => setTimeout(resolve, durationMs));
    await connection.send("Page.stopScreencast").catch(() => {});
    await frameDelivery;
  } finally {
    try { connection?.socket.close(); } catch {}
  }
}
