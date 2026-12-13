/**
 * Loopback /v1/responses SSE translation gateway (Channel B — lazy on-demand only).
 *
 * Phase 0 establishes the hardened loopback HTTP server contract:
 *   - Binds strictly to 127.0.0.1 (never public interfaces)
 *   - Constant-time Bearer token auth on /admin/* and /p/*
 *   - Strict body-size cap and request AbortController propagation on client disconnect
 *   - Standard OpenAI Responses SSE event framing helper (output_item.added ->
 *     content_part.added -> output_text.delta -> output_text.done -> output_item.done ->
 *     response.completed)
 *
 * Phase 2 wires `@earendil-works/pi-ai` true-streaming + multimodal (`input_image`)
 * translation into registered provider routes.
 */

import { timingSafeEqual, randomBytes } from "node:crypto";
import { createServer } from "node:http";

export const DEFAULT_MAX_BODY_BYTES = 16 * 1024 * 1024;

export function verifyBearerToken(headerValue, expectedToken) {
  if (typeof headerValue !== "string" || !headerValue.startsWith("Bearer ")) return false;
  const supplied = Buffer.from(headerValue.slice(7));
  const expected = Buffer.from(expectedToken);
  if (supplied.length !== expected.length) return false;
  return timingSafeEqual(supplied, expected);
}

export function formatSseEvent(eventName, payload) {
  return `event: ${eventName}\ndata: ${JSON.stringify(payload)}\n\n`;
}

export function createGatewayServer({
  token = randomBytes(24).toString("hex"),
  maxBodyBytes = DEFAULT_MAX_BODY_BYTES,
  streamHandler = null,
} = {}) {
  const routes = new Map();

  async function readJsonBody(req) {
    const chunks = [];
    let total = 0;
    for await (const chunk of req) {
      total += chunk.length;
      if (total > maxBodyBytes) {
        const err = new Error("Payload too large");
        err.statusCode = 413;
        throw err;
      }
      chunks.push(chunk);
    }
    const text = Buffer.concat(chunks).toString("utf8");
    return text.length === 0 ? {} : JSON.parse(text);
  }

  const server = createServer(async (req, res) => {
    const url = new URL(req.url ?? "/", "http://127.0.0.1");

    if (req.method === "GET" && url.pathname === "/healthz") {
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ ok: true, routes: routes.size }));
      return;
    }

    if (!verifyBearerToken(req.headers.authorization, token)) {
      res.writeHead(401, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: { message: "Unauthorized" } }));
      return;
    }

    if (req.method === "POST" && url.pathname === "/admin/routes") {
      try {
        const body = await readJsonBody(req);
        if (!body.id || typeof body.id !== "string") {
          res.writeHead(400, { "content-type": "application/json" });
          res.end(JSON.stringify({ error: { message: "Missing route id" } }));
          return;
        }
        routes.set(body.id, body);
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify({ ok: true, id: body.id }));
      } catch (err) {
        res.writeHead(err.statusCode ?? 400, { "content-type": "application/json" });
        res.end(JSON.stringify({ error: { message: err.message } }));
      }
      return;
    }

    const match = /^\/p\/([^/]+)\/v1\/responses$/.exec(url.pathname);
    if (req.method === "POST" && match) {
      const route = routes.get(match[1]);
      if (!route) {
        res.writeHead(404, { "content-type": "application/json" });
        res.end(JSON.stringify({ error: { message: `Unknown route: ${match[1]}` } }));
        return;
      }
      const abortController = new AbortController();
      req.on("close", () => {
        if (!res.writableEnded) abortController.abort();
      });
      try {
        const body = await readJsonBody(req);
        if (!streamHandler) {
          res.writeHead(501, { "content-type": "application/json" });
          res.end(JSON.stringify({ error: { message: "No upstream stream handler configured" } }));
          return;
        }
        await streamHandler({ route, body, res, signal: abortController.signal });
      } catch (err) {
        if (!res.headersSent) {
          res.writeHead(err.statusCode ?? 500, { "content-type": "application/json" });
          res.end(JSON.stringify({ error: { message: err.message } }));
        } else if (!res.writableEnded) {
          res.end();
        }
      }
      return;
    }

    res.writeHead(404, { "content-type": "application/json" });
    res.end(JSON.stringify({ error: { message: "Not found" } }));
  });

  return {
    server,
    token,
    routes,
    listen(port = 0) {
      return new Promise((resolveListen, reject) => {
        server.once("error", reject);
        server.listen(port, "127.0.0.1", () => {
          const addr = server.address();
          resolveListen({ host: "127.0.0.1", port: addr.port, token });
        });
      });
    },
    close() {
      return new Promise((resolveClose) => server.close(() => resolveClose()));
    },
  };
}
