#!/usr/bin/env node
/**
 * Isolated Loopback `/v1/responses` True-Streaming & Multimodal SSE Gateway
 * for Codex for Android Channel B (Extended Providers).
 *
 * Architectural contract:
 *  - ZERO Node.js is ever started on Channel A (Codex native).
 *  - Binds exclusively to 127.0.0.1 (never exposed to LAN/Wi-Fi).
 *  - Routes `/p/<providerId>/v1/responses` (or `/v1/responses`) to upstream
 *    OpenAI Chat Completions, Anthropic Messages, Gemini GenerateContent, or
 *    pass-through OpenAI Responses endpoints with zero buffering on SSE streams.
 *  - Credentials stay strictly inside Channel B's isolated providers file.
 */

import http from "node:http";
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import {
  ResponsesSseEmitter,
  buildAnthropicRequest,
  buildGeminiRequest,
  buildOpenAIChatRequest,
  consumeSseStream,
} from "./translator.mjs";

const DEFAULT_HOST = "127.0.0.1";

function readBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on("data", (chunk) => {
      total += chunk.length;
      if (total > 32 * 1024 * 1024) {
        reject(new Error("Payload exceeds 32 MiB limit"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => resolve(Buffer.concat(chunks).toString("utf8")));
    req.on("error", reject);
  });
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
  });
  res.end(body);
}

function loadProvidersFile(configPath) {
  if (!configPath || !existsSync(configPath)) return {};
  try {
    const parsed = JSON.parse(readFileSync(configPath, "utf8"));
    return parsed && typeof parsed.providers === "object" ? parsed.providers : {};
  } catch {
    return {};
  }
}

function buildUpstreamHeaders(provider, apiKind) {
  const headers = { "content-type": "application/json", accept: "text/event-stream, application/json" };
  if (provider.headers && typeof provider.headers === "object") {
    for (const [k, v] of Object.entries(provider.headers)) {
      if (k && v !== undefined && v !== null) headers[k] = String(v);
    }
  }
  const key = typeof provider.apiKey === "string" ? provider.apiKey.trim() : "";
  if (apiKind === "anthropic-messages") {
    if (!headers["anthropic-version"]) headers["anthropic-version"] = "2023-06-01";
    if (key) {
      if (provider.authHeader) headers.authorization = `Bearer ${key}`;
      else headers["x-api-key"] = key;
    }
  } else if (apiKind === "google-generative-ai") {
    if (key) {
      if (provider.authHeader) headers.authorization = `Bearer ${key}`;
      else headers["x-goog-api-key"] = key;
    }
  } else if (key) {
    headers.authorization = `Bearer ${key}`;
  }
  return headers;
}

function joinBaseUrl(baseUrl, suffix) {
  const clean = String(baseUrl || "").replace(/\/+$/, "");
  if (clean.endsWith(suffix)) return clean;
  return `${clean}${suffix}`;
}

function extractUpstreamErrorMessage(errText, status) {
  try {
    const parsed = JSON.parse(errText);
    const msg = parsed?.error?.message || parsed?.message || parsed?.detail;
    if (typeof msg === "string" && msg.trim()) return msg.trim().slice(0, 600);
  } catch {
    // plain text body
  }
  const trimmed = String(errText || "").trim();
  return trimmed ? trimmed.slice(0, 600) : `Upstream HTTP ${status}`;
}

async function handleUpstreamOpenAIChat(body, provider, res, stream) {
  const upstreamUrl = joinBaseUrl(provider.baseUrl, "/chat/completions");
  const reqPayload = buildOpenAIChatRequest({ ...body, stream }, provider);
  const headers = buildUpstreamHeaders(provider, "openai-completions");
  let upstream = await fetch(upstreamUrl, {
    method: "POST",
    headers,
    body: JSON.stringify(reqPayload),
  });
  // Transparent compatibility retry: some OpenAI-compatible proxies reject optional
  // `reasoning_effort`, `enable_thinking`, or `stream_options` with HTTP 400/422.
  if (
    (upstream.status === 400 || upstream.status === 422) &&
    (reqPayload.reasoning_effort !== undefined ||
      reqPayload.enable_thinking !== undefined ||
      reqPayload.stream_options !== undefined)
  ) {
    const fallbackPayload = { ...reqPayload };
    delete fallbackPayload.reasoning_effort;
    delete fallbackPayload.enable_thinking;
    delete fallbackPayload.stream_options;
    upstream = await fetch(upstreamUrl, {
      method: "POST",
      headers,
      body: JSON.stringify(fallbackPayload),
    });
  }
  if (!upstream.ok) {
    const errText = await upstream.text();
    const message = extractUpstreamErrorMessage(errText, upstream.status);
    console.error(`[gateway] upstream ${upstreamUrl} returned ${upstream.status}: ${message}`);
    sendJson(res, upstream.status, { error: { message, type: "upstream_error" } });
    return;
  }

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, { responseId, model: body.model });

  if (!stream) {
    const data = await upstream.json();
    const choice = data.choices?.[0]?.message || {};
    if (choice.reasoning_content || choice.reasoning) {
      emitter.pushReasoningDelta(choice.reasoning_content || choice.reasoning);
    }
    if (typeof choice.content === "string" && choice.content) {
      emitter.pushTextDelta(choice.content);
    }
    for (const [idx, tc] of (choice.tool_calls || []).entries()) {
      emitter.pushToolCallDelta({
        key: `idx_${idx}`,
        callId: tc.id,
        name: tc.function?.name,
        argsDelta: tc.function?.arguments || "",
      });
    }
    if (data.usage) emitter.setUsage(data.usage.prompt_tokens, data.usage.completion_tokens);
    sendJson(res, 200, emitter.buildFinalResponseObject());
    return;
  }

  res.writeHead(200, {
    "content-type": "text/event-stream; charset=utf-8",
    "cache-control": "no-cache",
    connection: "keep-alive",
  });
  emitter.start();

  await consumeSseStream(upstream.body, (_evt, dataStr) => {
    if (!dataStr || dataStr === "[DONE]") return;
    let chunk;
    try {
      chunk = JSON.parse(dataStr);
    } catch {
      return;
    }
    if (chunk.usage) {
      emitter.setUsage(chunk.usage.prompt_tokens, chunk.usage.completion_tokens);
    }
    const delta = chunk.choices?.[0]?.delta;
    if (!delta) return;
    const reasoning = delta.reasoning_content ?? delta.reasoning;
    if (typeof reasoning === "string" && reasoning) {
      emitter.pushReasoningDelta(reasoning);
    }
    if (typeof delta.content === "string" && delta.content) {
      emitter.pushTextDelta(delta.content);
    }
    if (Array.isArray(delta.tool_calls)) {
      for (const tc of delta.tool_calls) {
        const key = `tc_${tc.index ?? 0}`;
        emitter.pushToolCallDelta({
          key,
          callId: tc.id,
          name: tc.function?.name,
          argsDelta: tc.function?.arguments || "",
        });
      }
    }
  });
  emitter.finish();
}

async function handleUpstreamAnthropic(body, provider, res, stream) {
  const base = String(provider.baseUrl || "https://api.anthropic.com").replace(/\/+$/, "");
  const upstreamUrl = base.endsWith("/messages")
    ? base
    : base.endsWith("/v1")
      ? `${base}/messages`
      : `${base}/v1/messages`;
  const reqPayload = buildAnthropicRequest({ ...body, stream });
  const upstream = await fetch(upstreamUrl, {
    method: "POST",
    headers: buildUpstreamHeaders(provider, "anthropic-messages"),
    body: JSON.stringify(reqPayload),
  });
  if (!upstream.ok) {
    const errText = await upstream.text();
    sendJson(res, upstream.status, { error: { message: errText.slice(0, 600), type: "upstream_error" } });
    return;
  }

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, { responseId, model: body.model });

  if (!stream) {
    const data = await upstream.json();
    for (const [idx, block] of (data.content || []).entries()) {
      if (block.type === "thinking" && block.thinking) emitter.pushReasoningDelta(block.thinking);
      else if (block.type === "text" && block.text) emitter.pushTextDelta(block.text);
      else if (block.type === "tool_use") {
        emitter.pushToolCallDelta({
          key: `blk_${idx}`,
          callId: block.id,
          name: block.name,
          argsDelta: JSON.stringify(block.input ?? {}),
        });
      }
    }
    if (data.usage) emitter.setUsage(data.usage.input_tokens, data.usage.output_tokens);
    sendJson(res, 200, emitter.buildFinalResponseObject());
    return;
  }

  res.writeHead(200, {
    "content-type": "text/event-stream; charset=utf-8",
    "cache-control": "no-cache",
    connection: "keep-alive",
  });
  emitter.start();

  const activeToolBlocks = new Map();
  await consumeSseStream(upstream.body, (eventName, dataStr) => {
    if (!dataStr) return;
    let evt;
    try {
      evt = JSON.parse(dataStr);
    } catch {
      return;
    }
    const type = evt.type || eventName;
    if (type === "message_start" && evt.message?.usage) {
      emitter.setUsage(evt.message.usage.input_tokens, evt.message.usage.output_tokens || 0);
    } else if (type === "message_delta" && evt.usage) {
      emitter.setUsage(emitter.usage.input_tokens, evt.usage.output_tokens);
    } else if (type === "content_block_start" && evt.content_block?.type === "tool_use") {
      const key = `anth_${evt.index}`;
      activeToolBlocks.set(evt.index, key);
      emitter.pushToolCallDelta({
        key,
        callId: evt.content_block.id,
        name: evt.content_block.name,
        argsDelta: "",
      });
    } else if (type === "content_block_delta" && evt.delta) {
      if (evt.delta.type === "thinking_delta" && evt.delta.thinking) {
        emitter.pushReasoningDelta(evt.delta.thinking);
      } else if (evt.delta.type === "text_delta" && evt.delta.text) {
        emitter.pushTextDelta(evt.delta.text);
      } else if (evt.delta.type === "input_json_delta" && evt.delta.partial_json) {
        const key = activeToolBlocks.get(evt.index) || `anth_${evt.index}`;
        emitter.pushToolCallDelta({ key, argsDelta: evt.delta.partial_json });
      }
    }
  });
  emitter.finish();
}

async function handleUpstreamGemini(body, provider, res, stream) {
  const base = String(provider.baseUrl || "https://generativelanguage.googleapis.com/v1beta").replace(/\/+$/, "");
  const modelId = String(body.model || "").replace(/^models\//, "");
  const action = stream ? "streamGenerateContent?alt=sse" : "generateContent";
  const upstreamUrl = `${base}/models/${encodeURIComponent(modelId)}:${action}`;
  const reqPayload = buildGeminiRequest(body);

  const upstream = await fetch(upstreamUrl, {
    method: "POST",
    headers: buildUpstreamHeaders(provider, "google-generative-ai"),
    body: JSON.stringify(reqPayload),
  });
  if (!upstream.ok) {
    const errText = await upstream.text();
    sendJson(res, upstream.status, { error: { message: errText.slice(0, 600), type: "upstream_error" } });
    return;
  }

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, { responseId, model: body.model });
  let toolCounter = 0;

  const applyCandidate = (chunk) => {
    if (chunk.usageMetadata) {
      emitter.setUsage(chunk.usageMetadata.promptTokenCount, chunk.usageMetadata.candidatesTokenCount);
    }
    const parts = chunk.candidates?.[0]?.content?.parts || [];
    for (const part of parts) {
      if (part.thought && typeof part.text === "string") {
        emitter.pushReasoningDelta(part.text);
      } else if (typeof part.text === "string") {
        emitter.pushTextDelta(part.text);
      } else if (part.functionCall) {
        const key = `gem_${toolCounter++}`;
        emitter.pushToolCallDelta({
          key,
          callId: `${part.functionCall.name}_${toolCounter}`,
          name: part.functionCall.name,
          argsDelta: JSON.stringify(part.functionCall.args ?? {}),
        });
      }
    }
  };

  if (!stream) {
    applyCandidate(await upstream.json());
    sendJson(res, 200, emitter.buildFinalResponseObject());
    return;
  }

  res.writeHead(200, {
    "content-type": "text/event-stream; charset=utf-8",
    "cache-control": "no-cache",
    connection: "keep-alive",
  });
  emitter.start();
  await consumeSseStream(upstream.body, (_evt, dataStr) => {
    if (!dataStr) return;
    try {
      applyCandidate(JSON.parse(dataStr));
    } catch {
      // ignore malformed keepalive chunk
    }
  });
  emitter.finish();
}

export function createGatewayServer({
  port = 0,
  host = DEFAULT_HOST,
  configPath = process.env.CODEX_GATEWAY_CONFIG || "",
  providers = null,
  bearerToken = process.env.CODEX_GATEWAY_TOKEN || "",
} = {}) {
  const resolveProviders = () => (providers ? providers : loadProvidersFile(configPath));

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url || "/", `http://${host}`);

    if (req.method === "GET" && url.pathname === "/healthz") {
      sendJson(res, 200, {
        ok: true,
        service: "codex-channel-b-responses-gateway",
        wireApi: "responses",
        streaming: true,
        multimodal: true,
      });
      return;
    }

    if (bearerToken) {
      const auth = req.headers.authorization || "";
      if (auth !== `Bearer ${bearerToken}`) {
        sendJson(res, 401, { error: { message: "Unauthorized loopback gateway token" } });
        return;
      }
    }

    // Match `/p/<providerId>/v1/responses` or `/v1/responses`
    const providerRoute = /^\/p\/([^/]+)\/v1\/(responses|models)$/.exec(url.pathname);
    const rootRoute = /^\/v1\/(responses|models)$/.exec(url.pathname);
    const route = providerRoute
      ? { providerId: decodeURIComponent(providerRoute[1]), endpoint: providerRoute[2] }
      : rootRoute
        ? { providerId: null, endpoint: rootRoute[1] }
        : null;

    if (!route) {
      sendJson(res, 404, { error: { message: `Unknown route: ${url.pathname}` } });
      return;
    }

    const allProviders = resolveProviders();
    if (req.method === "GET" && route.endpoint === "models") {
      const selected = route.providerId ? [allProviders[route.providerId]].filter(Boolean) : Object.values(allProviders);
      const list = selected.flatMap((p) => (p.models || []).map((m) => ({ id: m.id, object: "model" })));
      sendJson(res, 200, { object: "list", data: list });
      return;
    }

    if (req.method === "POST" && route.endpoint === "responses") {
      let body;
      try {
        body = JSON.parse((await readBody(req)) || "{}");
      } catch (err) {
        sendJson(res, 400, { error: { message: `Invalid JSON body: ${err.message}` } });
        return;
      }

      const providerId = route.providerId || body.provider || Object.keys(allProviders)[0];
      const provider = providerId ? allProviders[providerId] : null;
      if (!provider || !provider.baseUrl) {
        sendJson(res, 400, {
          error: {
            message: providerId
              ? `Channel B provider "${providerId}" not configured or missing baseUrl`
              : "No Channel B provider configured",
          },
        });
        return;
      }

      const modelOverride = (provider.models || []).find((m) => m.id === body.model);
      const effectiveProvider = {
        ...provider,
        api: modelOverride?.api || provider.api || "openai-completions",
        baseUrl: modelOverride?.baseUrl || provider.baseUrl,
        modelReasoning: modelOverride?.reasoning === true,
        compat: { ...(provider.compat || {}), ...(modelOverride?.compat || {}) },
      };

      const stream = body.stream !== false;
      try {
        switch (effectiveProvider.api) {
          case "openai-responses":
          case "azure-openai-responses": {
            const upstreamUrl = joinBaseUrl(effectiveProvider.baseUrl, "/responses");
            const upstream = await fetch(upstreamUrl, {
              method: "POST",
              headers: buildUpstreamHeaders(effectiveProvider, effectiveProvider.api),
              body: JSON.stringify(body),
            });
            const ct = upstream.headers.get("content-type") || (stream ? "text/event-stream; charset=utf-8" : "application/json");
            res.writeHead(upstream.status, { "content-type": ct });
            if (upstream.body) {
              const reader = upstream.body.getReader();
              while (true) {
                const { done, value } = await reader.read();
                if (done) break;
                res.write(Buffer.from(value));
              }
            }
            res.end();
            return;
          }
          case "anthropic-messages":
            await handleUpstreamAnthropic(body, effectiveProvider, res, stream);
            return;
          case "google-generative-ai":
          case "google-interactions":
          case "google-vertex":
            await handleUpstreamGemini(body, effectiveProvider, res, stream);
            return;
          default:
            await handleUpstreamOpenAIChat(body, effectiveProvider, res, stream);
            return;
        }
      } catch (err) {
        console.error(`[gateway] upstream request failed:`, err);
        if (!res.headersSent) {
          sendJson(res, 502, { error: { message: err?.message || "Gateway upstream error" } });
        } else {
          res.end();
        }
        return;
      }
    }

    sendJson(res, 405, { error: { message: `Method not allowed: ${req.method}` } });
  });

  return {
    server,
    start() {
      return new Promise((resolve, reject) => {
        server.once("error", reject);
        server.listen(port, host, () => {
          const addr = server.address();
          resolve({ host, port: typeof addr === "object" && addr ? addr.port : port });
        });
      });
    },
    stop() {
      return new Promise((resolve) => server.close(() => resolve()));
    },
  };
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const port = Number(process.env.CODEX_GATEWAY_PORT || 0);
  const gw = createGatewayServer({ port });
  gw.start().then(({ host, port: bound }) => {
    console.log(JSON.stringify({ ready: true, host, port: bound }));
  });
}
