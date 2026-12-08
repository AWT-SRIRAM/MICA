// MICA Custom Paste Short-Link Engine (Cloudflare Worker + KV binding: MICA_PASTES)
// Deploy free on Cloudflare Workers (100k req/day free, 1GB KV free) and set MICA_PASTE_BASE_URL.

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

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
    return new Response("MICA Paste Engine", { status: 200, headers: CORS_HEADERS });
  },
};
