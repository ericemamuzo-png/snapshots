import { createBrowserUseSession, captureBrowserUsePage, connectBrowserUseSession, stopBrowserUseSession } from "./browser-use.js";

function makeZip(files) {
  const crcTable = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
    crcTable[n] = c >>> 0;
  }
  const crc32 = bytes => {
    let c = 0xffffffff;
    for (const b of bytes) c = crcTable[(c ^ b) & 255] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  };
  const enc = new TextEncoder(), local = [], central = [];
  let offset = 0;
  const u16 = v => new Uint8Array([v & 255, (v >>> 8) & 255]);
  const u32 = v => new Uint8Array([v & 255, (v >>> 8) & 255, (v >>> 16) & 255, (v >>> 24) & 255]);
  const join = parts => {
    const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
    let at = 0;
    for (const p of parts) { out.set(p, at); at += p.length; }
    return out;
  };
  for (const file of files) {
    const name = enc.encode(file.name), data = file.data, crc = crc32(data);
    const localHeader = join([u32(0x04034b50), u16(20), u16(0), u16(0), u16(0), u16(0), u32(crc), u32(data.length), u32(data.length), u16(name.length), u16(0), name]);
    local.push(localHeader, data);
    const centralHeader = join([u32(0x02014b50), u16(20), u16(20), u16(0), u16(0), u16(0), u16(0), u32(crc), u32(data.length), u32(data.length), u16(name.length), u16(0), u16(0), u16(0), u16(0), u32(0), u32(offset), name]);
    central.push(centralHeader);
    offset += localHeader.length + data.length;
  }
  const centralDirectory = join(central), body = join(local);
  return join([body, centralDirectory, u32(0x06054b50), u16(0), u16(0), u16(files.length), u16(files.length), u32(centralDirectory.length), u32(body.length), u16(0)]);
}

export async function captureBrowserUseSegments(env, sessionId, targetId, width, height, scale) {
  const connection = await connectBrowserUseSession(env, sessionId, targetId);
  try {
    await connection.send("Page.enable");
    await connection.send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });
    await connection.send("Runtime.evaluate", {
      expression: "for(const el of [document.documentElement,document.body,document.scrollingElement]){if(el){el.style.setProperty('scroll-behavior','auto','important');el.style.setProperty('scroll-snap-type','none','important');el.style.setProperty('overflow-anchor','none','important');}}",
    });
    const metrics = await connection.send("Page.getLayoutMetrics");
    const pageHeight = Math.ceil(metrics.cssContentSize?.height || metrics.contentSize?.height || height);
    if (pageHeight > height * 50) throw new Error("This page exceeds the 50-image split limit. Increase the viewport height.");
    const count = Math.max(1, Math.ceil(pageHeight / height));
    const files = [];
    for (let i = 0; i < count; i++) {
      await connection.send("Runtime.evaluate", { expression: "window.scrollTo(0," + (i * height) + ")" });
      await new Promise(resolve => setTimeout(resolve, 220));
      const shot = await connection.send("Page.captureScreenshot", { format: "png", fromSurface: true, captureBeyondViewport: false });
      if (!shot.data) throw new Error("A screenshot segment was empty.");
      const raw = atob(shot.data), bytes = new Uint8Array(raw.length);
      for (let j = 0; j < raw.length; j++) bytes[j] = raw.charCodeAt(j);
      files.push({ name: "screenshot-" + String(i + 1).padStart(2, "0") + ".png", data: bytes });
    }
    return makeZip(files);
  } finally {
    try { connection.socket.close(); } catch {}
  }
}

export async function captureBrowserUseSplitStandalone(env, url, width, height, scale) {
  const session = await createBrowserUseSession(env, width, height, scale, url.toString());
  try {
    return await captureBrowserUseSegments(env, session.sessionId, session.targetId, width, height, scale);
  } finally {
    await stopBrowserUseSession(env, session.sessionId).catch(() => {});
  }
}

export async function captureBrowserUseStandalone(env, url, width, height, scale, fullPage = false) {
  const session = await createBrowserUseSession(env, width, height, scale, url.toString());
  try {
    return await captureBrowserUsePage(env, session.sessionId, session.targetId, fullPage);
  } finally {
    await stopBrowserUseSession(env, session.sessionId).catch(() => {});
  }
}
