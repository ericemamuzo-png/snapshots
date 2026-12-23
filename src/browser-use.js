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

export async function streamBrowserUseRecording(env, sessionId, targetId, width, height, scale, duration, autoScroll, scrollSpeed, onFrame, onPrepared = async () => {}) {
  let connection;
  let frameDelivery = Promise.resolve();
  try {
    connection = await connectBrowserUseSession(env, sessionId, targetId, message => {
      if (message.method !== "Page.screencastFrame") return;
      const params = message.params || {};
      const acknowledge = () => params.sessionId
        ? connection?.send("Page.screencastFrameAck", { sessionId: params.sessionId }).catch(() => {})
        : undefined;
      const captureTimestamp = Number.isFinite(params.metadata?.timestamp) ? params.metadata.timestamp : null;
      if (params.data) frameDelivery = frameDelivery.then(() => onFrame(params.data, captureTimestamp)).then(acknowledge, () => {
        try { connection?.socket.close(); } catch {}
      });
      else acknowledge();
    });
    await connection.send("Page.enable");
    await connection.send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });

    // Select the scroll container before recording without moving the page.
    if (autoScroll) {
      const targetResult = await connection.send("Runtime.evaluate", {
        expression: `(() => {
          const html = document.documentElement;
          const root = document.scrollingElement || html;
          const rootMax = Math.max(0, root.scrollHeight - root.clientHeight);
          if (rootMax > 1) {
            window.__snapshotsAutoScrollTarget = root;
            return {ok:true, target:"document"};
          }
          const candidates = [];
          for (const el of document.querySelectorAll("*")) {
            if (!/(auto|scroll|overlay)/.test(getComputedStyle(el).overflowY)) continue;
            const rect = el.getBoundingClientRect();
            const max = Math.max(0, el.scrollHeight - el.clientHeight);
            const h = Math.max(0, Math.min(rect.bottom, innerHeight) - Math.max(rect.top, 0));
            const w = Math.max(0, Math.min(rect.right, innerWidth) - Math.max(rect.left, 0));
            if (max > 1 && h > 20 && w > 20) candidates.push({el,max,area:h*w});
          }
          candidates.sort((a,b)=>(b.max*Math.sqrt(b.area))-(a.max*Math.sqrt(a.area)));
          if (!candidates.length) return {ok:false,reason:"No visible scrollable element has remaining content."};
          window.__snapshotsAutoScrollTarget=candidates[0].el;
          return {ok:true, target:"nested"};
        })()`,
        returnByValue: true,
        userGesture: true,
      });
      const target = targetResult.result?.value || targetResult.result?.result?.value || {};
      if (!target.ok) throw new Error("Automatic scrolling could not start. " + String(target.reason || "No scrollable element was found."));
    }

    // Verify that the prepared browser can produce an image frame. This probe is discarded and never enters the video.
    const captureProbe = await connection.send("Page.captureScreenshot", { format: "jpeg", quality: 30, fromSurface: true });
    if (!captureProbe.data) throw new Error("The browser capture system did not return a preparation frame.");

    // Browser preparation is complete. Wait until the client has initialized its encoder and output target.
    await onPrepared();

    const effectiveScale = Math.min(scale, 1920 / width, 1440 / height);
    await connection.send("Page.startScreencast", {
      format: "jpeg", quality: 85,
      maxWidth: Math.max(320, Math.floor(width * effectiveScale)),
      maxHeight: Math.max(320, Math.floor(height * effectiveScale)),
      everyNthFrame: 1,
    });

    if (autoScroll) {
      const scrollResult = await connection.send("Runtime.evaluate", {
        expression: `(async () => {
          const el=window.__snapshotsAutoScrollTarget;
          if(!el||!el.isConnected) throw new Error("The selected scroll area is no longer available.");
          const html=document.documentElement, body=document.body, root=document.scrollingElement||html;
          const isRoot=el===root||el===html||el===body;
          const getTop=()=>isRoot?(window.scrollY||root.scrollTop||0):el.scrollTop;
          const setTop=value=>{if(isRoot)window.scrollTo(0,value);else el.scrollTop=value;};
          const properties=["scroll-behavior","scroll-snap-type","overflow-anchor"];
          const save=node=>Object.fromEntries(properties.map(name=>[name,{value:node.style.getPropertyValue(name),priority:node.style.getPropertyPriority(name)}]));
          const restore=(node,saved)=>{for(const name of properties){const item=saved[name];item.value?node.style.setProperty(name,item.value,item.priority):node.style.removeProperty(name);}};
          const savedEl=save(el),savedHtml=save(html),savedBody=body?save(body):null;
          for(const node of [el,html,body].filter(Boolean)){
            node.style.setProperty("scroll-behavior","auto","important");
            node.style.setProperty("scroll-snap-type","none","important");
            node.style.setProperty("overflow-anchor","none","important");
          }
          const stepPx=0.1, incrementsPerSecond=${scrollSpeed};
          const startedAt=performance.now(); let totalIncrements=0,stableBottomFrames=0,timedOut=false;
          try {
            while(stableBottomFrames<30) {
              if(performance.now()-startedAt>600000){timedOut=true;break;}
              await new Promise(resolve=>requestAnimationFrame(resolve));
              const now=performance.now();
              const dueIncrements=Math.floor((now-startedAt)*incrementsPerSecond/1000);
              const increments=Math.max(0,dueIncrements-totalIncrements);
              if(increments>0){
                const max=Math.max(0,el.scrollHeight-el.clientHeight);
                const nextTop=Math.min(max,getTop()+increments*stepPx);
                setTop(nextTop);
                totalIncrements=dueIncrements;
              }
              const currentMax=Math.max(0,el.scrollHeight-el.clientHeight);
              if(getTop()>=currentMax-0.05)stableBottomFrames++;else stableBottomFrames=0;
            }
          } finally {
            restore(el,savedEl);restore(html,savedHtml);if(body&&savedBody)restore(body,savedBody);
            try{delete window.__snapshotsAutoScrollTarget;}catch{}
          }
          if(timedOut)throw new Error("Automatic scrolling stopped after the ten-minute safety limit.");
          return {ok:true};
        })()`,
        awaitPromise: true,
        returnByValue: true,
        userGesture: true,
      }, 610000);
      const result = scrollResult.result?.value || scrollResult.result?.result?.value || {};
      if (!result.ok) throw new Error("Automatic scrolling did not complete.");
    } else {
      await new Promise(resolve => setTimeout(resolve, duration * 1000));
    }
    await connection.send("Page.stopScreencast").catch(() => {});
    await frameDelivery;
  } finally {
    try { connection?.socket.close(); } catch {}
  }
}
