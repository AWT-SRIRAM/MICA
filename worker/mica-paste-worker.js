// MICA Custom Paste Short-Link Engine (Cloudflare Worker + KV binding: MICA_PASTES)
// Deploy free on Cloudflare Workers (100k req/day free, 1GB KV free) and set MICA_PASTE_BASE_URL.

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, If-None-Match",
  "Access-Control-Expose-Headers": "ETag",
};

function normalizeUsername(raw) {
  const clean = String(raw || "").trim().replace(/^@+/, "").toLowerCase();
  return /^[a-z0-9._-]{3,32}$/.test(clean) ? clean : null;
}

function mergeSnapshots(existing, incoming) {
  const base = existing && typeof existing === "object" ? existing : {};
  const inc = incoming && typeof incoming === "object" ? incoming : {};
  const liked = { ...(base.liked || {}) };
  for (const [k, v] of Object.entries(inc.liked || {})) {
    if (!v || typeof v !== "object") continue;
    const prev = liked[k];
    if (!prev || Number(v.updatedAt || 0) >= Number(prev.updatedAt || 0)) {
      liked[k] = v;
    }
  }
  const playlists = { ...(base.playlists || {}) };
  for (const [k, v] of Object.entries(inc.playlists || {})) {
    if (!v || typeof v !== "object") continue;
    const prev = playlists[k];
    if (!prev || Number(v.updatedAt || 0) >= Number(prev.updatedAt || 0)) {
      playlists[k] = v;
    }
  }
  const historyMap = { ...(base.history || {}) };
  for (const [k, v] of Object.entries(inc.history || {})) {
    if (!v || typeof v !== "object") continue;
    const prev = historyMap[k];
    if (!prev || Number(v.playedAt || 0) >= Number(prev.playedAt || 0)) {
      historyMap[k] = v;
    }
  }
  const sortedHistory = Object.entries(historyMap)
    .sort((a, b) => Number(b[1]?.playedAt || 0) - Number(a[1]?.playedAt || 0))
    .slice(0, 200);
  return {
    liked,
    playlists,
    history: Object.fromEntries(sortedHistory),
    updatedAt: Date.now(),
  };
}

function randomId(len = 7) {
  const chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  const bytes = new Uint8Array(len);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < len; i++) out += chars[bytes[i] % chars.length];
  return out;
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }
    const url = new URL(request.url);
    if (url.pathname === "/health") {
      return new Response(
        JSON.stringify({ ok: true, service: "mica-paste", version: "1.1.0.2" }),
        { status: 200, headers: { ...CORS_HEADERS, "Content-Type": "application/json" } }
      );
    }
    if (request.method === "POST" && url.pathname === "/p") {
      const body = (await request.text()).trim();
      if (!body.startsWith("MICA:PLAYLIST:") || body.length > 256 * 1024) {
        return new Response("Invalid payload", { status: 400, headers: CORS_HEADERS });
      }
      const b64 = body.slice("MICA:PLAYLIST:".length);
      if (!/^[A-Za-z0-9_-]+$/.test(b64)) {
        return new Response("Invalid encoding", { status: 400, headers: CORS_HEADERS });
      }
      const id = randomId(7);
      await env.MICA_PASTES.put(id, body, { expirationTtl: 365 * 24 * 3600 });
      return new Response(
        JSON.stringify({ id, url: `https://awt-sriram.github.io/MICA/p?id=${id}` }),
        {
          status: 201,
          headers: { ...CORS_HEADERS, "Content-Type": "application/json" },
        }
      );
    }
    if (request.method === "GET" && url.pathname.startsWith("/p/")) {
      const id = url.pathname.slice(3).trim();
      if (!/^[A-Za-z0-9_-]{4,24}$/.test(id)) {
        return new Response("Invalid ID", { status: 400, headers: CORS_HEADERS });
      }
      const payload = await env.MICA_PASTES.get(id);
      if (!payload) {
        return new Response("Not found", { status: 404, headers: CORS_HEADERS });
      }
      return new Response(payload, {
        status: 200,
        headers: {
          ...CORS_HEADERS,
          "Content-Type": "text/plain; charset=utf-8",
          "Cache-Control": "public, max-age=31536000, immutable",
        },
      });
    }
    if (url.pathname.startsWith("/sync/")) {
      const parts = url.pathname.slice(6).split("/").filter(Boolean);
      const username = normalizeUsername(parts[0] ? decodeURIComponent(parts[0]) : "");
      if (!username) {
        return new Response(
          JSON.stringify({ error: "Username must be 3-32 chars (a-z, 0-9, ., _, -)" }),
          { status: 400, headers: { ...CORS_HEADERS, "Content-Type": "application/json" } }
        );
      }
      const kvKey = `sync:${username}`;
      if (request.method === "GET" && parts.length === 1) {
        const raw = await env.MICA_PASTES.get(kvKey);
        const data = raw ? JSON.parse(raw) : { liked: {}, playlists: {}, history: {}, updatedAt: 0 };
        const etag = `"${username}-${data.updatedAt || 0}"`;
        if (request.headers.get("If-None-Match") === etag) {
          return new Response(null, { status: 304, headers: { ...CORS_HEADERS, ETag: etag } });
        }
        return new Response(JSON.stringify({ username, ...data }), {
          status: 200,
          headers: { ...CORS_HEADERS, "Content-Type": "application/json", ETag: etag, "Cache-Control": "no-store" },
        });
      }
      if (request.method === "POST" && parts.length === 2 && parts[1] === "merge") {
        const bodyText = await request.text();
        if (bodyText.length > 2 * 1024 * 1024) {
          return new Response(JSON.stringify({ error: "Payload too large" }), {
            status: 413,
            headers: { ...CORS_HEADERS, "Content-Type": "application/json" },
          });
        }
        const incoming = JSON.parse(bodyText || "{}");
        const existingRaw = await env.MICA_PASTES.get(kvKey);
        const existing = existingRaw ? JSON.parse(existingRaw) : null;
        const merged = mergeSnapshots(existing, incoming);
        await env.MICA_PASTES.put(kvKey, JSON.stringify(merged));
        const etag = `"${username}-${merged.updatedAt}"`;
        return new Response(JSON.stringify({ username, ...merged }), {
          status: 200,
          headers: { ...CORS_HEADERS, "Content-Type": "application/json", ETag: etag },
        });
      }
    }
    return new Response("MICA Paste Engine", { status: 200, headers: CORS_HEADERS });
  },
};
