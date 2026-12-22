const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type",
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data, null, 2), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...corsHeaders },
  });
}

function isPrivateIPv4(host) {
  const parts = host.split(".").map(Number);
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) return false;
  const [a, b] = parts;
  return a === 10 || a === 127 || a === 0 ||
    (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) ||
    (a === 192 && b === 168) ||
    (a === 100 && b >= 64 && b <= 127);
}

function validateTarget(raw) {
  let target;
  try { target = new URL(raw); } catch { throw new Error("Provide a valid website URL."); }
  if (!["http:", "https:"].includes(target.protocol)) throw new Error("Only HTTP and HTTPS websites are supported.");
  if (target.username || target.password) throw new Error("URLs containing embedded credentials are not allowed.");
  const host = target.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
      host === "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:") ||
      isPrivateIPv4(host)) {
    throw new Error("Private and local network addresses are not allowed.");
  }
  return target;
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { headers: corsHeaders });
    }

    const url = new URL(request.url);
    if (url.pathname === "/" || url.pathname === "/health") {
      return json({ service: "Snapshots", status: "ready", endpoint: "/capture?url=https://example.com" });
    }
    const testOnly = url.pathname === "/test-capture";
    if (url.pathname !== "/capture" && !testOnly) return json({ error: "Not found" }, 404);
    if (request.method !== "GET") return json({ error: "Use GET for screenshot capture." }, 405);
    if (!testOnly) {
      const supplied = request.headers.get("Authorization") || "";
      if (!env.CAPTURE_TOKEN || supplied !== `Bearer ${env.CAPTURE_TOKEN}`) return json({ error: "Unauthorized" }, 401);
    }

    let target;
    try {
      target = validateTarget(testOnly ? "https://the-kings-empire.vercel.app/properties.html" : (url.searchParams.get("url") || ""));
    } catch (error) {
      return json({ error: error.message }, 400);
    }

    const width = Math.min(2560, Math.max(320, Number(url.searchParams.get("width")) || 390));
    const height = Math.min(4000, Math.max(320, Number(url.searchParams.get("height")) || 844));
    const scale = Math.min(3, Math.max(1, Number(url.searchParams.get("scale")) || 2));
    const fullPage = url.searchParams.get("fullPage") === "true";

    try {
      const screenshot = await env.BROWSER.quickAction("screenshot", {
        url: target.toString(),
        viewport: {
          width: Math.round(width),
          height: Math.round(height),
          deviceScaleFactor: scale,
          isMobile: width <= 600,
          hasTouch: width <= 600,
        },
        screenshotOptions: { type: "png", fullPage },
        gotoOptions: { waitUntil: "domcontentloaded", timeout: 45000 },
        waitForTimeout: 1400,
        actionTimeout: 60000,
      });

      const bytes = await screenshot.arrayBuffer();
      if (testOnly) {
        const sample = Array.from(new Uint8Array(bytes).slice(0, 8));
        return json({ ok: screenshot.ok, status: screenshot.status, contentType: screenshot.headers.get("Content-Type"), byteLength: bytes.byteLength, pngSignature: sample, target: target.toString() });
      }
      const filename = (target.hostname.replace(/[^a-z0-9.-]/gi, "-") || "website") + "-snapshot.png";
      const headers = new Headers(screenshot.headers);
      headers.set("Content-Type", "image/png");
      headers.set("Content-Disposition", `attachment; filename="${filename}"`);
      headers.set("Cache-Control", "no-store");
      for (const [key, value] of Object.entries(corsHeaders)) headers.set(key, value);
      return new Response(bytes, { status: screenshot.status || 200, headers });
    } catch (error) {
      return json({ error: "Screenshot capture failed.", detail: String(error?.message || error) }, 502);
    }
  },
};
