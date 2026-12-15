#!/usr/bin/env node
/**
 * Isolated Loopback `/v1/responses` True-Streaming, Multimodal, Full-Tools & WebSearch SSE Gateway
 * for Codex for Android Channel B (Extended Providers).
 *
 * Architectural contract:
 *  - ZERO Node.js is ever started on Channel A (Codex native).
 *  - Binds exclusively to 127.0.0.1 (never exposed to LAN/Wi-Fi).
 *  - Routes `/p/<providerId>/v1/responses` to upstream OpenAI Chat Completions, Anthropic Messages,
 *    Google Gemini GenerateContent, or native Responses pass-through with zero buffering on SSE.
 *  - Full Codex tool parity: flattens/restores `namespace` & `custom` tools, preserves
 *    `reasoning_content` / `signature` / `thoughtSignature` across tool turns, and executes live
 *    `web_search` / `open_page` seamlessly when Codex enables web search for third-party models.
 *  - Mobile resilience: SSE keepalive heartbeats, transient 429/5xx/TCP retries, and automatic
 *    `reasoning_content` / optional-param 400 recovery.
 */

import http from "node:http";
import { randomUUID } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { dirname } from "node:path";
import { PiRuntime } from "./pi-runtime.mjs";
import {
  GATEWAY_WEB_OPEN_TOOL,
  GATEWAY_WEB_SEARCH_TOOL,
  ResponsesSseEmitter,
  buildAnthropicRequest,
  buildGeminiRequest,
  buildOpenAIChatRequest,
  buildToolCatalog,
  consumeSseStream,
} from "./translator.mjs";

const DEFAULT_HOST = "127.0.0.1";
const MAX_WEB_HOPS = 5;
const KEEPALIVE_INTERVAL_MS = 12_000;
const WEB_FETCH_TIMEOUT_MS = 12_000;

class BoundedLruCache {
  constructor(maxSize = 256) {
    this.maxSize = maxSize;
    this.map = new Map();
  }
  get(key) {
    if (!this.map.has(key)) return null;
    const val = this.map.get(key);
    this.map.delete(key);
    this.map.set(key, val);
    return val;
  }
  set(key, value) {
    if (!key) return;
    if (this.map.has(key)) this.map.delete(key);
    this.map.set(key, value);
    if (this.map.size > this.maxSize) {
      const oldest = this.map.keys().next().value;
      this.map.delete(oldest);
    }
  }
}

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

function sendJson(res, status, payload, extraHeaders = {}) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    ...extraHeaders,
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

function formatGatewayErrorMessage(err, fallback = "Gateway upstream error") {
  const raw = String(err?.message || err || fallback).trim() || fallback;
  const activeProxy =
    process.env.HTTPS_PROXY ||
    process.env.https_proxy ||
    process.env.HTTP_PROXY ||
    process.env.http_proxy ||
    process.env.ALL_PROXY ||
    process.env.all_proxy ||
    "";
  if (activeProxy && /ECONNREFUSED|ENOTFOUND|EHOSTUNREACH/i.test(raw)) {
    return `System proxy (${activeProxy}) refused connection: ${raw}. Please turn on your proxy app or clear the system/Wi-Fi proxy.`;
  }
  return raw;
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

function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}

async function fetchWithRetry(url, init, { maxRetries = 2 } = {}) {
  let lastErr = null;
  for (let attempt = 0; attempt <= maxRetries; attempt++) {
    try {
      const resp = await fetch(url, init);
      if ((resp.status === 429 || resp.status === 502 || resp.status === 503 || resp.status === 504) && attempt < maxRetries) {
        try {
          await resp.body?.cancel();
        } catch {
          // ignore
        }
        await sleep(400 * (attempt + 1));
        continue;
      }
      return resp;
    } catch (err) {
      lastErr = err;
      if (attempt < maxRetries) {
        await sleep(400 * (attempt + 1));
        continue;
      }
      throw lastErr;
    }
  }
  throw lastErr || new Error("Upstream fetch failed");
}

// ============================================================================
// Built-in Live Web Search & Page Reader for Channel B Third-Party Models
// ============================================================================

function decodeHtmlEntities(str) {
  return String(str || "")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/&#x27;/g, "'")
    .replace(/&nbsp;/g, " ")
    .replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n)))
    .trim();
}

function stripHtmlTags(html) {
  return decodeHtmlEntities(
    String(html || "")
      .replace(/<script[\s\S]*?<\/script>/gi, " ")
      .replace(/<style[\s\S]*?<\/style>/gi, " ")
      .replace(/<noscript[\s\S]*?<\/noscript>/gi, " ")
      .replace(/<[^>]+>/g, " ")
      .replace(/\s+/g, " "),
  );
}

function unwrapDdgHref(rawHref) {
  const decoded = decodeHtmlEntities(rawHref);
  if (decoded.includes("uddg=")) {
    const m = /[?&]uddg=([^&]+)/.exec(decoded);
    if (m) {
      try {
        return decodeURIComponent(m[1]);
      } catch {
        // fall through
      }
    }
  }
  if (decoded.startsWith("//")) return `https:${decoded}`;
  return decoded;
}

async function searchDuckDuckGoHtml(query, maxResults) {
  const url = `https://html.duckduckgo.com/html/?q=${encodeURIComponent(query)}`;
  const resp = await fetch(url, {
    headers: {
      "user-agent":
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
      accept: "text/html,application/xhtml+xml",
      "accept-language": "zh-CN,zh;q=0.9,en;q=0.8",
    },
    signal: AbortSignal.timeout(WEB_FETCH_TIMEOUT_MS),
  });
  if (!resp.ok) return [];
  const html = await resp.text();
  const results = [];
  const linkRe = /<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  const snippetRe = /<a[^>]*class="[^"]*result__snippet[^"]*"[^>]*>([\s\S]*?)<\/a>|<div[^>]*class="[^"]*result__snippet[^"]*"[^>]*>([\s\S]*?)<\/div>/gi;

  const links = [];
  let m;
  while ((m = linkRe.exec(html)) !== null && links.length < maxResults) {
    const href = unwrapDdgHref(m[1]);
    const title = stripHtmlTags(m[2]);
    if (href.startsWith("http") && title) links.push({ title, url: href });
  }
  const snippets = [];
  while ((m = snippetRe.exec(html)) !== null && snippets.length < maxResults) {
    snippets.push(stripHtmlTags(m[1] || m[2] || ""));
  }
  for (let i = 0; i < links.length; i++) {
    results.push({ title: links[i].title, url: links[i].url, snippet: snippets[i] || "" });
  }
  return results;
}

async function searchBingRssHost(host, query, maxResults) {
  const url = `https://${host}/search?format=rss&q=${encodeURIComponent(query)}`;
  const resp = await fetch(url, {
    headers: {
      "user-agent": "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
      accept: "application/rss+xml, application/xml, text/xml",
    },
    signal: AbortSignal.timeout(6_000),
  });
  if (!resp.ok) return [];
  const xml = await resp.text();
  const results = [];
  const itemRe = /<item>([\s\S]*?)<\/item>/gi;
  let m;
  while ((m = itemRe.exec(xml)) !== null && results.length < maxResults) {
    const block = m[1];
    const title = stripHtmlTags(/<title>([\s\S]*?)<\/title>/i.exec(block)?.[1] || "");
    const link = decodeHtmlEntities(/<link>([\s\S]*?)<\/link>/i.exec(block)?.[1] || "");
    const desc = stripHtmlTags(/<description>([\s\S]*?)<\/description>/i.exec(block)?.[1] || "");
    if (title && link.startsWith("http")) {
      results.push({ title, url: link, snippet: desc });
    }
  }
  return results;
}

async function searchWikipedia(query, maxResults) {
  const hasCjk = /[\u4e00-\u9fff]/.test(query);
  const host = hasCjk ? "zh.wikipedia.org" : "en.wikipedia.org";
  const url = `https://${host}/w/api.php?action=query&list=search&srsearch=${encodeURIComponent(query)}&srlimit=${maxResults}&format=json`;
  const resp = await fetch(url, {
    headers: { "user-agent": "CodexAndroid/1.0" },
    signal: AbortSignal.timeout(WEB_FETCH_TIMEOUT_MS),
  });
  if (!resp.ok) return [];
  const data = await resp.json();
  return (data?.query?.search || []).map((item) => ({
    title: item.title,
    url: `https://${host}/wiki/${encodeURIComponent(String(item.title || "").replace(/ /g, "_"))}`,
    snippet: stripHtmlTags(item.snippet || ""),
  }));
}

async function searchBingRss(query, maxResults) {
  return searchBingRssHost("www.bing.com", query, maxResults);
}

async function searchBingCnRss(query, maxResults) {
  return searchBingRssHost("cn.bing.com", query, maxResults);
}

export async function defaultExecuteWebSearch(query, maxResults = 6) {
  const cleanQuery = String(query || "").trim();
  const limit = Math.max(1, Math.min(10, Number(maxResults) || 6));
  if (!cleanQuery) return { query: cleanQuery, results: [], error: "Empty query" };

  // Race fast global & CN-reachable search engines in parallel so blocked hosts never stall 15s
  const primaryEngines = [searchBingRss, searchBingCnRss, searchDuckDuckGoHtml];
  try {
    const firstHit = await Promise.any(
      primaryEngines.map(async (fn) => {
        const res = await fn(cleanQuery, limit);
        if (!Array.isArray(res) || res.length === 0) throw new Error("empty");
        return res;
      }),
    );
    if (firstHit && firstHit.length > 0) {
      return { query: cleanQuery, results: firstHit };
    }
  } catch {
    // Fall through to Wikipedia fallback
  }

  try {
    const wiki = await searchWikipedia(cleanQuery, limit);
    if (wiki.length > 0) return { query: cleanQuery, results: wiki };
  } catch {
    // ignore
  }
  return { query: cleanQuery, results: [], note: "No web search results returned from upstream engines." };
}

function isSafePublicUrl(rawUrl) {
  try {
    const u = new URL(rawUrl);
    if (u.protocol !== "http:" && u.protocol !== "https:") return false;
    const h = u.hostname.toLowerCase();
    if (
      h === "localhost" ||
      h === "127.0.0.1" ||
      h === "::1" ||
      h.startsWith("10.") ||
      h.startsWith("192.168.") ||
      h.startsWith("169.254.") ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(h)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

export async function defaultExecuteWebOpen(rawUrl) {
  const url = String(rawUrl || "").trim();
  if (!isSafePublicUrl(url)) {
    return { url, error: "Blocked or invalid URL (only public http/https URLs are allowed)." };
  }
  try {
    const resp = await fetch(url, {
      headers: {
        "user-agent":
          "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        accept: "text/html,application/xhtml+xml,text/plain,application/json",
      },
      redirect: "follow",
      signal: AbortSignal.timeout(WEB_FETCH_TIMEOUT_MS),
    });
    if (!resp.ok) return { url, status: resp.status, error: `HTTP ${resp.status}` };
    const ct = resp.headers.get("content-type") || "";
    const rawText = await resp.text();
    const cleaned = ct.includes("html") ? stripHtmlTags(rawText) : rawText;
    return {
      url: resp.url || url,
      content: cleaned.slice(0, 10_000),
      truncated: cleaned.length > 10_000,
    };
  } catch (err) {
    return { url, error: err?.message || "Failed to fetch URL" };
  }
}

async function runGatewayWebTool(call, emitter, { webSearchExecutor, webOpenExecutor }) {
  let args = {};
  try {
    args = JSON.parse(call.arguments || "{}");
  } catch {
    args = {};
  }
  if (call.name === GATEWAY_WEB_SEARCH_TOOL) {
    const query = String(args.query || "").trim();
    const wsItem = emitter.beginWebSearchCall({ type: "search", query, queries: query ? [query] : [] });
    const result = await webSearchExecutor(query, args.max_results || 6);
    emitter.completeWebSearchCall(wsItem);
    return JSON.stringify(result);
  }
  const url = String(args.url || "").trim();
  const wsItem = emitter.beginWebSearchCall({ type: "open_page", url });
  const result = await webOpenExecutor(url);
  emitter.completeWebSearchCall(wsItem);
  return JSON.stringify(result);
}

// ============================================================================
// OpenAI Chat Completions Handler (DeepSeek, Qwen, Kimi, GLM, OpenRouter, etc.)
// ============================================================================

async function fetchOpenAIChatWithCompatFallback(upstreamUrl, headers, body, provider, toolCatalog, reasoningCache, baseReq) {
  let reqPayload = baseReq;
  let upstream = await fetchWithRetry(upstreamUrl, {
    method: "POST",
    headers,
    body: JSON.stringify(reqPayload),
  });

  if (upstream.status === 400 || upstream.status === 422) {
    const firstErrText = await upstream.text();
    const lower = firstErrText.toLowerCase();

    // Case 1: DeepSeek / Kimi / GLM thinking-mode requires `reasoning_content` on assistant tool_calls
    if (lower.includes("reasoning_content") && lower.includes("must be passed back")) {
      const retryPayload = buildOpenAIChatRequest(body, provider, {
        toolCatalog,
        reasoningCache,
        forceReasoningContent: true,
      });
      retryPayload.messages = reqPayload.messages.map((m) =>
        m.role === "assistant" && Array.isArray(m.tool_calls) && m.reasoning_content === undefined
          ? { ...m, reasoning_content: "" }
          : m,
      );
      return {
        upstream: await fetchWithRetry(upstreamUrl, {
          method: "POST",
          headers,
          body: JSON.stringify(retryPayload),
        }),
        usedPayload: retryPayload,
      };
    }

    // Case 2: Proxy rejects optional `reasoning_effort`, `enable_thinking`, `stream_options`, or `reasoning_content`
    const hasOptional =
      reqPayload.reasoning_effort !== undefined ||
      reqPayload.enable_thinking !== undefined ||
      reqPayload.stream_options !== undefined ||
      reqPayload.messages.some((m) => "reasoning_content" in m);
    if (hasOptional) {
      const fallbackPayload = { ...reqPayload };
      delete fallbackPayload.reasoning_effort;
      delete fallbackPayload.enable_thinking;
      delete fallbackPayload.stream_options;
      if (lower.includes("reasoning_content") && !lower.includes("must be passed")) {
        fallbackPayload.messages = fallbackPayload.messages.map((m) => {
          if (!("reasoning_content" in m)) return m;
          const copy = { ...m };
          delete copy.reasoning_content;
          return copy;
        });
      }
      return {
        upstream: await fetchWithRetry(upstreamUrl, {
          method: "POST",
          headers,
          body: JSON.stringify(fallbackPayload),
        }),
        usedPayload: fallbackPayload,
      };
    }

    // Return synthetic failed response preserving already-read body
    return {
      upstream: new Response(firstErrText, { status: upstream.status, headers: upstream.headers }),
      usedPayload: reqPayload,
    };
  }

  return { upstream, usedPayload: reqPayload };
}

async function handleUpstreamOpenAIChat(body, provider, res, stream, ctx) {
  const upstreamUrl = joinBaseUrl(provider.baseUrl, "/chat/completions");
  const toolCatalog = buildToolCatalog(body);
  const headers = buildUpstreamHeaders(provider, "openai-completions");
  const baseReq = buildOpenAIChatRequest({ ...body, stream }, provider, {
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, {
    responseId,
    model: body.model,
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  let headersSent = false;
  let keepaliveTimer = null;
  const ensureSseHeaders = () => {
    if (headersSent || !stream) return;
    headersSent = true;
    res.writeHead(200, {
      "content-type": "text/event-stream; charset=utf-8",
      "cache-control": "no-cache",
      connection: "keep-alive",
      "x-reasoning-included": "true",
    });
    emitter.start();
    keepaliveTimer = setInterval(() => emitter.writeKeepalive(), KEEPALIVE_INTERVAL_MS);
  };

  try {
    let activePayload = baseReq;
    for (let hop = 0; hop <= MAX_WEB_HOPS; hop++) {
      const { upstream, usedPayload } = await fetchOpenAIChatWithCompatFallback(
        upstreamUrl,
        headers,
        body,
        provider,
        toolCatalog,
        ctx.reasoningCache,
        activePayload,
      );
      activePayload = usedPayload;

      if (!upstream.ok) {
        const errText = await upstream.text();
        const message = extractUpstreamErrorMessage(errText, upstream.status);
        console.error(`[gateway] upstream ${upstreamUrl} returned ${upstream.status}: ${message}`);
        if (!headersSent) {
          sendJson(res, upstream.status, { error: { message, type: "upstream_error" } });
        } else {
          emitter.fail(message);
        }
        return;
      }

      const hopToolCalls = new Map();
      let hopReasoning = "";
      let hopText = "";

      if (!stream) {
        const data = await upstream.json();
        const choice = data.choices?.[0]?.message || {};
        const rc = choice.reasoning_content || choice.reasoning || "";
        if (rc) {
          hopReasoning += rc;
          emitter.pushReasoningDelta(rc);
        }
        if (typeof choice.content === "string" && choice.content) {
          hopText += choice.content;
          emitter.pushTextDelta(choice.content);
        }
        for (const [idx, tc] of (choice.tool_calls || []).entries()) {
          const entry = {
            key: `hop${hop}_idx_${idx}`,
            id: tc.id || `call_${hop}_${idx}`,
            name: tc.function?.name || "",
            arguments: tc.function?.arguments || "",
          };
          hopToolCalls.set(idx, entry);
        }
        if (data.usage) emitter.addUsage(data.usage.prompt_tokens, data.usage.completion_tokens);
      } else {
        ensureSseHeaders();
        await consumeSseStream(upstream.body, (_evt, dataStr) => {
          if (!dataStr || dataStr === "[DONE]") return;
          let chunk;
          try {
            chunk = JSON.parse(dataStr);
          } catch {
            return;
          }
          if (chunk.usage) {
            emitter.addUsage(chunk.usage.prompt_tokens, chunk.usage.completion_tokens);
          }
          const delta = chunk.choices?.[0]?.delta;
          if (!delta) return;
          const reasoning = delta.reasoning_content ?? delta.reasoning;
          if (typeof reasoning === "string" && reasoning) {
            hopReasoning += reasoning;
            emitter.pushReasoningDelta(reasoning);
          }
          if (typeof delta.content === "string" && delta.content) {
            hopText += delta.content;
            emitter.pushTextDelta(delta.content);
          }
          if (Array.isArray(delta.tool_calls)) {
            for (const tc of delta.tool_calls) {
              const idx = tc.index ?? 0;
              let entry = hopToolCalls.get(idx);
              if (!entry) {
                entry = {
                  key: `hop${hop}_tc_${idx}`,
                  id: tc.id || `call_${hop}_${idx}`,
                  name: tc.function?.name || "",
                  arguments: "",
                  emittedToCodex: false,
                };
                hopToolCalls.set(idx, entry);
              } else {
                if (tc.id && !entry.id) entry.id = tc.id;
                if (tc.function?.name && !entry.name) entry.name = tc.function.name;
              }
              if (tc.function?.arguments) entry.arguments += tc.function.arguments;

              const route = entry.name ? toolCatalog.wireToRoute.get(entry.name) : null;
              if (entry.name && !route?.isGatewayWebTool) {
                if (!entry.emittedToCodex) {
                  entry.emittedToCodex = true;
                  emitter.pushToolCallDelta({
                    key: entry.key,
                    callId: entry.id,
                    name: entry.name,
                    argsDelta: entry.arguments,
                  });
                } else if (tc.function?.arguments) {
                  emitter.pushToolCallDelta({
                    key: entry.key,
                    callId: entry.id,
                    name: entry.name,
                    argsDelta: tc.function.arguments,
                  });
                }
              }
            }
          }
        });
      }

      const calls = [...hopToolCalls.values()];
      const gatewayWebCalls = calls.filter((c) => toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);
      const codexCalls = calls.filter((c) => !toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);

      // Emit non-streaming or late-named Codex tool calls
      for (const c of codexCalls) {
        if (!c.emittedToCodex) {
          emitter.pushToolCallDelta({ key: c.key, callId: c.id, name: c.name, argsDelta: c.arguments });
        }
      }

      if (gatewayWebCalls.length > 0 && codexCalls.length === 0 && hop < MAX_WEB_HOPS) {
        // Intercept gateway web search/open calls transparently inside this turn!
        const toolResults = [];
        for (const wc of gatewayWebCalls) {
          const out = await runGatewayWebTool(wc, emitter, ctx);
          toolResults.push({ role: "tool", tool_call_id: wc.id, content: out });
        }
        const assistantMsg = {
          role: "assistant",
          content: hopText || null,
          tool_calls: gatewayWebCalls.map((wc) => ({
            id: wc.id,
            type: "function",
            function: { name: wc.name, arguments: wc.arguments || "{}" },
          })),
        };
        if (hopReasoning || activePayload.messages.some((m) => "reasoning_content" in m)) {
          assistantMsg.reasoning_content = hopReasoning;
        }
        activePayload = {
          ...activePayload,
          messages: [...activePayload.messages, assistantMsg, ...toolResults],
        };
        continue;
      }

      break;
    }

    if (!stream) {
      sendJson(res, 200, emitter.buildFinalResponseObject(), { "x-reasoning-included": "true" });
    } else {
      emitter.finish();
    }
  } catch (err) {
    console.error("[gateway] OpenAI chat stream error:", err);
    if (!headersSent) {
      sendJson(res, 502, { error: { message: formatGatewayErrorMessage(err, "Gateway stream error") } });
    } else {
      emitter.fail(formatGatewayErrorMessage(err, "Gateway stream error"));
    }
  } finally {
    if (keepaliveTimer) clearInterval(keepaliveTimer);
  }
}

// ============================================================================
// Anthropic Messages Handler (Claude 3.7 / 4 / 4.5 / 4.6 + Extended Thinking)
// ============================================================================

async function handleUpstreamAnthropic(body, provider, res, stream, ctx) {
  const base = String(provider.baseUrl || "https://api.anthropic.com").replace(/\/+$/, "");
  const upstreamUrl = base.endsWith("/messages")
    ? base
    : base.endsWith("/v1")
      ? `${base}/messages`
      : `${base}/v1/messages`;
  const toolCatalog = buildToolCatalog(body);
  const headers = buildUpstreamHeaders(provider, "anthropic-messages");
  let activePayload = buildAnthropicRequest({ ...body, stream }, provider, {
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, {
    responseId,
    model: body.model,
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  let headersSent = false;
  let keepaliveTimer = null;
  const ensureSseHeaders = () => {
    if (headersSent || !stream) return;
    headersSent = true;
    res.writeHead(200, {
      "content-type": "text/event-stream; charset=utf-8",
      "cache-control": "no-cache",
      connection: "keep-alive",
      "x-reasoning-included": "true",
    });
    emitter.start();
    keepaliveTimer = setInterval(() => emitter.writeKeepalive(), KEEPALIVE_INTERVAL_MS);
  };

  try {
    for (let hop = 0; hop <= MAX_WEB_HOPS; hop++) {
      let upstream = await fetchWithRetry(upstreamUrl, {
        method: "POST",
        headers,
        body: JSON.stringify(activePayload),
      });
      if ((upstream.status === 400 || upstream.status === 422) && activePayload.thinking) {
        const retryPayload = { ...activePayload };
        delete retryPayload.thinking;
        upstream = await fetchWithRetry(upstreamUrl, {
          method: "POST",
          headers,
          body: JSON.stringify(retryPayload),
        });
        activePayload = retryPayload;
      }
      if (!upstream.ok) {
        const errText = await upstream.text();
        const message = extractUpstreamErrorMessage(errText, upstream.status);
        if (!headersSent) {
          sendJson(res, upstream.status, { error: { message, type: "upstream_error" } });
        } else {
          emitter.fail(message);
        }
        return;
      }

      const hopToolCalls = new Map();
      let hopThinking = "";
      let hopSignature = "";
      let hopText = "";

      if (!stream) {
        const data = await upstream.json();
        for (const [idx, block] of (data.content || []).entries()) {
          if (block.type === "thinking") {
            if (block.thinking) {
              hopThinking += block.thinking;
              emitter.pushReasoningDelta(block.thinking);
            }
            if (block.signature) {
              hopSignature = block.signature;
              emitter.setReasoningSignature(block.signature);
            }
          } else if (block.type === "text" && block.text) {
            hopText += block.text;
            emitter.pushTextDelta(block.text);
          } else if (block.type === "tool_use") {
            hopToolCalls.set(idx, {
              key: `hop${hop}_blk_${idx}`,
              id: block.id,
              name: block.name,
              arguments: JSON.stringify(block.input ?? {}),
              emittedToCodex: false,
            });
          }
        }
        if (data.usage) emitter.addUsage(data.usage.input_tokens, data.usage.output_tokens);
      } else {
        ensureSseHeaders();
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
            emitter.addUsage(evt.message.usage.input_tokens, evt.message.usage.output_tokens || 0);
          } else if (type === "message_delta" && evt.usage) {
            emitter.addUsage(0, evt.usage.output_tokens || 0);
          } else if (type === "content_block_start" && evt.content_block?.type === "tool_use") {
            const entry = {
              key: `hop${hop}_anth_${evt.index}`,
              id: evt.content_block.id,
              name: evt.content_block.name,
              arguments: "",
              emittedToCodex: false,
            };
            hopToolCalls.set(evt.index, entry);
            const route = toolCatalog.wireToRoute.get(entry.name);
            if (!route?.isGatewayWebTool) {
              entry.emittedToCodex = true;
              emitter.pushToolCallDelta({ key: entry.key, callId: entry.id, name: entry.name, argsDelta: "" });
            }
          } else if (type === "content_block_delta" && evt.delta) {
            if (evt.delta.type === "thinking_delta" && evt.delta.thinking) {
              hopThinking += evt.delta.thinking;
              emitter.pushReasoningDelta(evt.delta.thinking);
            } else if (evt.delta.type === "signature_delta" && evt.delta.signature) {
              hopSignature += evt.delta.signature;
              emitter.setReasoningSignature(hopSignature);
            } else if (evt.delta.type === "text_delta" && evt.delta.text) {
              hopText += evt.delta.text;
              emitter.pushTextDelta(evt.delta.text);
            } else if (evt.delta.type === "input_json_delta" && evt.delta.partial_json) {
              const entry = hopToolCalls.get(evt.index);
              if (entry) {
                entry.arguments += evt.delta.partial_json;
                if (entry.emittedToCodex) {
                  emitter.pushToolCallDelta({ key: entry.key, argsDelta: evt.delta.partial_json });
                }
              }
            }
          }
        });
      }

      const calls = [...hopToolCalls.values()];
      const gatewayWebCalls = calls.filter((c) => toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);
      const codexCalls = calls.filter((c) => !toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);
      for (const c of codexCalls) {
        if (!c.emittedToCodex) {
          emitter.pushToolCallDelta({ key: c.key, callId: c.id, name: c.name, argsDelta: c.arguments });
        }
      }

      if (gatewayWebCalls.length > 0 && codexCalls.length === 0 && hop < MAX_WEB_HOPS) {
        const assistantContent = [];
        if (hopThinking && hopSignature) {
          assistantContent.push({ type: "thinking", thinking: hopThinking, signature: hopSignature });
        }
        if (hopText) assistantContent.push({ type: "text", text: hopText });
        const userToolResults = [];
        for (const wc of gatewayWebCalls) {
          let inputObj = {};
          try {
            inputObj = JSON.parse(wc.arguments || "{}");
          } catch {
            inputObj = {};
          }
          assistantContent.push({ type: "tool_use", id: wc.id, name: wc.name, input: inputObj });
          const out = await runGatewayWebTool(wc, emitter, ctx);
          userToolResults.push({ type: "tool_result", tool_use_id: wc.id, content: out });
        }
        activePayload = {
          ...activePayload,
          messages: [
            ...activePayload.messages,
            { role: "assistant", content: assistantContent },
            { role: "user", content: userToolResults },
          ],
        };
        continue;
      }

      break;
    }

    if (!stream) {
      sendJson(res, 200, emitter.buildFinalResponseObject(), { "x-reasoning-included": "true" });
    } else {
      emitter.finish();
    }
  } catch (err) {
    console.error("[gateway] Anthropic stream error:", err);
    if (!headersSent) {
      sendJson(res, 502, { error: { message: formatGatewayErrorMessage(err, "Gateway stream error") } });
    } else {
      emitter.fail(formatGatewayErrorMessage(err, "Gateway stream error"));
    }
  } finally {
    if (keepaliveTimer) clearInterval(keepaliveTimer);
  }
}

// ============================================================================
// Google Gemini GenerateContent Handler (with thoughtSignature & Web Search)
// ============================================================================

async function handleUpstreamGemini(body, provider, res, stream, ctx) {
  const base = String(provider.baseUrl || "https://generativelanguage.googleapis.com/v1beta").replace(/\/+$/, "");
  const modelId = String(body.model || "").replace(/^models\//, "");
  const action = stream ? "streamGenerateContent?alt=sse" : "generateContent";
  const upstreamUrl = `${base}/models/${encodeURIComponent(modelId)}:${action}`;
  const toolCatalog = buildToolCatalog(body);
  const headers = buildUpstreamHeaders(provider, "google-generative-ai");
  let activePayload = buildGeminiRequest(body, provider, {
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
  const emitter = new ResponsesSseEmitter(res, {
    responseId,
    model: body.model,
    toolCatalog,
    reasoningCache: ctx.reasoningCache,
  });

  let headersSent = false;
  let keepaliveTimer = null;
  const ensureSseHeaders = () => {
    if (headersSent || !stream) return;
    headersSent = true;
    res.writeHead(200, {
      "content-type": "text/event-stream; charset=utf-8",
      "cache-control": "no-cache",
      connection: "keep-alive",
      "x-reasoning-included": "true",
    });
    emitter.start();
    keepaliveTimer = setInterval(() => emitter.writeKeepalive(), KEEPALIVE_INTERVAL_MS);
  };

  try {
    let toolCounter = 0;
    for (let hop = 0; hop <= MAX_WEB_HOPS; hop++) {
      const upstream = await fetchWithRetry(upstreamUrl, {
        method: "POST",
        headers,
        body: JSON.stringify(activePayload),
      });
      if (!upstream.ok) {
        const errText = await upstream.text();
        const message = extractUpstreamErrorMessage(errText, upstream.status);
        if (!headersSent) {
          sendJson(res, upstream.status, { error: { message, type: "upstream_error" } });
        } else {
          emitter.fail(message);
        }
        return;
      }

      const hopToolCalls = [];
      const hopModelParts = [];

      const applyCandidate = (chunk) => {
        if (chunk.usageMetadata) {
          emitter.setUsage(chunk.usageMetadata.promptTokenCount, chunk.usageMetadata.candidatesTokenCount);
        }
        const parts = chunk.candidates?.[0]?.content?.parts || [];
        for (const part of parts) {
          if (part.thoughtSignature) emitter.setThoughtSignature(part.thoughtSignature);
          if (part.thought && typeof part.text === "string") {
            emitter.pushReasoningDelta(part.text);
          } else if (typeof part.text === "string") {
            emitter.pushTextDelta(part.text);
            hopModelParts.push({ text: part.text });
          } else if (part.functionCall) {
            const callId = `${part.functionCall.name}_${++toolCounter}`;
            const entry = {
              key: `gem_${toolCounter}`,
              id: callId,
              name: part.functionCall.name,
              arguments: JSON.stringify(part.functionCall.args ?? {}),
              rawPart: part,
              emittedToCodex: false,
            };
            hopToolCalls.push(entry);
            hopModelParts.push(part);
            const route = toolCatalog.wireToRoute.get(entry.name);
            if (!route?.isGatewayWebTool) {
              entry.emittedToCodex = true;
              emitter.pushToolCallDelta({
                key: entry.key,
                callId: entry.id,
                name: entry.name,
                argsDelta: entry.arguments,
              });
            }
          }
        }
      };

      if (!stream) {
        applyCandidate(await upstream.json());
      } else {
        ensureSseHeaders();
        await consumeSseStream(upstream.body, (_evt, dataStr) => {
          if (!dataStr) return;
          try {
            applyCandidate(JSON.parse(dataStr));
          } catch {
            // ignore keepalive chunk
          }
        });
      }

      const gatewayWebCalls = hopToolCalls.filter((c) => toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);
      const codexCalls = hopToolCalls.filter((c) => !toolCatalog.wireToRoute.get(c.name)?.isGatewayWebTool);

      if (gatewayWebCalls.length > 0 && codexCalls.length === 0 && hop < MAX_WEB_HOPS) {
        const userParts = [];
        for (const wc of gatewayWebCalls) {
          const out = await runGatewayWebTool(wc, emitter, ctx);
          userParts.push({ functionResponse: { name: wc.name, response: { result: out } } });
        }
        activePayload = {
          ...activePayload,
          contents: [
            ...activePayload.contents,
            { role: "model", parts: hopModelParts },
            { role: "user", parts: userParts },
          ],
        };
        continue;
      }

      break;
    }

    if (!stream) {
      sendJson(res, 200, emitter.buildFinalResponseObject(), { "x-reasoning-included": "true" });
    } else {
      emitter.finish();
    }
  } catch (err) {
    console.error("[gateway] Gemini stream error:", err);
    if (!headersSent) {
      sendJson(res, 502, { error: { message: formatGatewayErrorMessage(err, "Gateway stream error") } });
    } else {
      emitter.fail(formatGatewayErrorMessage(err, "Gateway stream error"));
    }
  } finally {
    if (keepaliveTimer) clearInterval(keepaliveTimer);
  }
}

// ============================================================================
// HTTP Loopback Server
// ============================================================================

const DEFAULT_CODEX_REASONING_LEVELS = [
  { effort: "none", description: "Fast direct response without extra reasoning" },
  { effort: "minimal", description: "Minimal reasoning for quick tasks" },
  { effort: "low", description: "Light reasoning with fast turnaround" },
  { effort: "medium", description: "Balanced reasoning depth and speed" },
  { effort: "high", description: "Deep reasoning for complex coding & debugging" },
  { effort: "xhigh", description: "Maximum reasoning depth for hard problems" },
];

/**
 * Builds a spec-compliant upstream Codex `ModelInfo` entry for any Channel B model.
 * Exposed via `GET /p/<providerId>/v1/models` (`model_catalog_url`) so upstream `codex-cli`
 * unlocks full native Codex capabilities (`apply_patch`, `unified_exec`, `web_search`,
 * `multi_agent` v2, skills/plugins/apps instructions, verbosity, reasoning levels)
 * for every third-party model without modifying upstream `codex-cli`!
 */
export function buildCodexCatalogModelInfo(m, priority = 10) {
  const slug = String(m.id || "").trim();
  const displayName = String(m.name || slug).trim() || slug;
  const ctxWindow = Number(m.contextWindow || m.context_window || 200_000);
  const supportsReasoning = m.reasoning !== false;
  const rawInput = Array.isArray(m.input) ? m.input : ["text", "image"];
  const modalities = ["text"];
  if (rawInput.includes("image")) modalities.push("image");
  return {
    slug,
    display_name: displayName,
    description: `${m.provider ? `[${m.provider}] ` : ""}${displayName} via Pi-AI Gateway`,
    default_reasoning_level: supportsReasoning ? "medium" : null,
    supported_reasoning_levels: supportsReasoning ? DEFAULT_CODEX_REASONING_LEVELS : [],
    shell_type: "unified_exec",
    visibility: "list",
    supported_in_api: true,
    priority,
    additional_speed_tiers: [],
    service_tiers: [],
    default_service_tier: null,
    availability_nux: null,
    upgrade: null,
    include_skills_usage_instructions: true,
    include_plugin_usage_instructions: true,
    include_apps_usage_instructions: true,
    supports_reasoning_summary_parameter: true,
    default_reasoning_summary: "auto",
    support_verbosity: true,
    default_verbosity: "medium",
    apply_patch_tool_type: "freeform",
    web_search_tool_type: "text",
    truncation_policy: { mode: "tokens", limit: 10_000 },
    supports_image_detail_original: modalities.includes("image"),
    context_window: ctxWindow,
    max_context_window: ctxWindow,
    auto_compact_token_limit: null,
    effective_context_window_percent: 95,
    experimental_supported_tools: ["clock"],
    input_modalities: modalities,
    supports_search_tool: false,
    use_responses_lite: false,
    tool_mode: null,
    multi_agent_version: "v2",
  };
}

export function createGatewayServer({
  port = 0,
  host = DEFAULT_HOST,
  configPath = process.env.CODEX_GATEWAY_CONFIG || "",
  dataDir = process.env.CODEX_GATEWAY_DATA_DIR || (configPath ? dirname(configPath) : ""),
  providers = null,
  bearerToken = process.env.CODEX_GATEWAY_TOKEN || "",
  webSearchExecutor = defaultExecuteWebSearch,
  webOpenExecutor = defaultExecuteWebOpen,
} = {}) {
  const piRuntime = new PiRuntime({
    dataDir: dataDir || null,
    inlineProviders: providers || null,
  });
  const resolveLegacyProviders = () => (providers ? providers : loadProvidersFile(configPath));
  const reasoningCache = new BoundedLruCache(256);
  const ctx = { reasoningCache, webSearchExecutor, webOpenExecutor };

  const parseJsonBody = async (req) => {
    const raw = await readBody(req);
    return raw ? JSON.parse(raw) : {};
  };

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url || "/", `http://${host}`);

    if (req.method === "GET" && url.pathname === "/healthz") {
      sendJson(res, 200, {
        ok: true,
        service: "codex-channel-b-responses-gateway",
        wireApi: "responses",
        piAiEngine: true,
        piAiVersion: "1.10.0",
        providerCount: piRuntime.models.getProviders().length,
        modelCount: piRuntime.models.getModels().length,
        streaming: true,
        multimodal: true,
        webSearch: true,
        namespaceTools: true,
        reasoningRoundTrip: true,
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

    // ========================================================================
    // Pi-AI Channel B Management Endpoints (`/_gw/*`)
    // ========================================================================
    if (url.pathname.startsWith("/_gw/")) {
      try {
        if (req.method === "GET" && url.pathname === "/_gw/catalog") {
          const providerFilter = url.searchParams.get("provider") || null;
          const onlyAvailable = url.searchParams.get("onlyAvailable") === "true";
          const snap = await piRuntime.getCatalogSnapshot({ providerFilter, onlyAvailable });
          sendJson(res, 200, snap);
          return;
        }

        if (req.method === "GET" && url.pathname === "/_gw/models-config") {
          sendJson(res, 200, piRuntime.getModelsConfig());
          return;
        }

        if (req.method === "PUT" && url.pathname === "/_gw/models-config") {
          const body = await parseJsonBody(req);
          const payload = typeof body.rawText === "string" ? body.rawText : (body.config || body);
          const out = piRuntime.setModelsConfig(payload);
          sendJson(res, 200, out);
          return;
        }

        const provCfgMatch = /^\/_gw\/models-config\/provider\/([^/]+)$/.exec(url.pathname);
        if (provCfgMatch) {
          const provId = decodeURIComponent(provCfgMatch[1]);
          if (req.method === "PUT") {
            const body = await parseJsonBody(req);
            const out = piRuntime.setProviderConfig(provId, body.entry || body);
            sendJson(res, 200, out);
            return;
          }
          if (req.method === "DELETE") {
            const out = piRuntime.removeProviderConfig(provId);
            sendJson(res, 200, out);
            return;
          }
        }

        if (req.method === "POST" && url.pathname === "/_gw/auth/api-key") {
          const body = await parseJsonBody(req);
          const out = await piRuntime.setApiKey(body.providerId, body.apiKey);
          sendJson(res, 200, out);
          return;
        }

        const authDeleteMatch = /^\/_gw\/auth\/([^/]+)$/.exec(url.pathname);
        if (req.method === "DELETE" && authDeleteMatch) {
          const provId = decodeURIComponent(authDeleteMatch[1]);
          const out = await piRuntime.logout(provId);
          sendJson(res, 200, out);
          return;
        }

        if (req.method === "POST" && url.pathname === "/_gw/auth/oauth/start") {
          const body = await parseJsonBody(req);
          const out = piRuntime.startOAuthLogin(body.providerId);
          sendJson(res, 200, out);
          return;
        }

        const oauthStatusMatch = /^\/_gw\/auth\/oauth\/status\/([^/]+)$/.exec(url.pathname);
        if (req.method === "GET" && oauthStatusMatch) {
          const status = piRuntime.getOAuthStatus(decodeURIComponent(oauthStatusMatch[1]));
          if (!status) {
            sendJson(res, 404, { error: { message: "OAuth session not found" } });
            return;
          }
          sendJson(res, 200, status);
          return;
        }

        const oauthPromptMatch = /^\/_gw\/auth\/oauth\/prompt\/([^/]+)$/.exec(url.pathname);
        if (req.method === "POST" && oauthPromptMatch) {
          const body = await parseJsonBody(req);
          const out = piRuntime.submitOAuthPrompt(decodeURIComponent(oauthPromptMatch[1]), body.value ?? "");
          sendJson(res, 200, out);
          return;
        }

        const oauthCancelMatch = /^\/_gw\/auth\/oauth\/cancel\/([^/]+)$/.exec(url.pathname);
        if (req.method === "POST" && oauthCancelMatch) {
          const out = piRuntime.cancelOAuth(decodeURIComponent(oauthCancelMatch[1]));
          sendJson(res, 200, out);
          return;
        }

        if (req.method === "POST" && url.pathname === "/_gw/probe") {
          const body = await parseJsonBody(req);
          const out = await piRuntime.probeProvider(body);
          sendJson(res, 200, out);
          return;
        }

        if (req.method === "POST" && url.pathname === "/_gw/match-catalog") {
          const body = await parseJsonBody(req);
          const out = piRuntime.matchCatalog(body);
          sendJson(res, 200, out);
          return;
        }

        if (req.method === "GET" && url.pathname === "/_gw/prefs") {
          sendJson(res, 200, piRuntime.getPrefs());
          return;
        }

        if (req.method === "PUT" && url.pathname === "/_gw/prefs") {
          const body = await parseJsonBody(req);
          sendJson(res, 200, piRuntime.updatePrefs(body));
          return;
        }

        if (req.method === "POST" && url.pathname === "/_gw/reload") {
          piRuntime.reload();
          sendJson(res, 200, { ok: true, error: piRuntime._configError });
          return;
        }

        sendJson(res, 404, { error: { message: `Unknown gateway route: ${url.pathname}` } });
      } catch (err) {
        sendJson(res, 400, { error: { message: err?.message || String(err) } });
      }
      return;
    }

    // ========================================================================
    // Codex Responses API Loopback Bridge (`/p/<providerId>/v1/responses`)
    // ========================================================================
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

    if (req.method === "GET" && route.endpoint === "models") {
      const legacyProviders = resolveLegacyProviders();
      const pid = route.providerId;
      const piList = pid
        ? piRuntime.models.getModels(pid)
        : piRuntime.models.getModels();
      const seen = new Map();
      const addModel = (entry) => {
        if (!entry || !entry.id) return;
        const id = String(entry.id).trim();
        if (!id || seen.has(id)) return;
        seen.set(id, entry);
      };
      for (const m of piList) addModel(m);
      if (pid && legacyProviders[pid]?.models) {
        for (const m of legacyProviders[pid].models) {
          addModel({
            id: typeof m === "string" ? m : m.id,
            name: typeof m === "string" ? m : (m.name || m.id),
            provider: pid,
            reasoning: typeof m === "object" ? m.reasoning !== false : true,
            input: typeof m === "object" && Array.isArray(m.input) ? m.input : ["text", "image"],
            contextWindow: typeof m === "object" ? (m.contextWindow || 200_000) : 200_000,
          });
        }
      } else if (!pid) {
        for (const [lpid, lp] of Object.entries(legacyProviders)) {
          for (const m of (lp.models || [])) {
            addModel({
              id: typeof m === "string" ? m : m.id,
              name: typeof m === "string" ? m : (m.name || m.id),
              provider: lpid,
              reasoning: typeof m === "object" ? m.reasoning !== false : true,
              input: typeof m === "object" && Array.isArray(m.input) ? m.input : ["text", "image"],
              contextWindow: typeof m === "object" ? (m.contextWindow || 200_000) : 200_000,
            });
          }
        }
      }
      const catalogList = Array.from(seen.values());
      const data = catalogList.map((m) => ({ id: m.id, object: "model", owned_by: m.provider || pid || "channel-b" }));
      const models = catalogList.map((m, idx) => buildCodexCatalogModelInfo(m, idx + 1));
      sendJson(res, 200, { object: "list", data, models });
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

      const legacyProviders = resolveLegacyProviders();
      const providerId = route.providerId || body.provider || Object.keys(legacyProviders)[0];
      const piProvider = providerId ? piRuntime.models.getProvider(providerId) : null;
      const legacyProvider = providerId ? legacyProviders[providerId] : null;

      if (!piProvider && (!legacyProvider || !legacyProvider.baseUrl)) {
        sendJson(res, 400, {
          error: {
            message: providerId
              ? `Channel B provider "${providerId}" not configured`
              : "No Channel B provider configured",
          },
        });
        return;
      }

      const stream = body.stream !== false;

      // Primary path: Real `@earendil-works/pi-ai@1.10.0` runtime (ALL 44 built-in + custom + OAuth providers).
      // Legacy direct translator is used only when inline test providers explicitly bypass PiRuntime.
      const usePiAiEngine = Boolean(piProvider) && !providers;

      if (usePiAiEngine) {
        // Never kill long reasoning/tool streams on socket idle timeout
        if (typeof req.setTimeout === "function") req.setTimeout(0);
        if (typeof res.setTimeout === "function") res.setTimeout(0);
        const abortController = new AbortController();
        // CRITICAL (Node 18+): req 'close' fires as soon as readBody(req) consumes the body!
        // Only res 'close' before res.writableEnded indicates an actual client disconnect.
        res.on("close", () => {
          if (!res.writableEnded) abortController.abort();
        });
        const responseId = `resp_${randomUUID().replace(/-/g, "").slice(0, 20)}`;
        const toolCatalog = buildToolCatalog(body);
        const emitter = new ResponsesSseEmitter(res, {
          responseId,
          model: body.model,
          toolCatalog,
          reasoningCache,
        });
        try {
          await piRuntime.executeResponsesRequest({
            providerId,
            body,
            emitter,
            stream,
            res,
            signal: abortController.signal,
            reasoningCache,
            webSearchExecutor,
            webOpenExecutor,
            maxWebHops: MAX_WEB_HOPS,
          });
        } catch (err) {
          console.error(`[gateway] Pi-AI stream error (${providerId}/${body.model}):`, err);
          if (!res.headersSent) {
            sendJson(res, 502, { error: { message: formatGatewayErrorMessage(err, "Pi-AI upstream error") } });
          } else {
            emitter.fail(formatGatewayErrorMessage(err, "Pi-AI upstream error"));
          }
        }
        return;
      }

      // Direct translator path (preserves full compatibility with unit tests & custom overrides)
      const provider = legacyProvider;
      const modelOverride = (provider.models || []).find((m) => m.id === body.model);
      const effectiveProvider = {
        ...provider,
        api: modelOverride?.api || provider.api || "openai-completions",
        baseUrl: modelOverride?.baseUrl || provider.baseUrl,
        modelReasoning: modelOverride?.reasoning === true,
        compat: { ...(provider.compat || {}), ...(modelOverride?.compat || {}) },
      };

      try {
        switch (effectiveProvider.api) {
          case "openai-responses":
          case "azure-openai-responses": {
            const upstreamUrl = joinBaseUrl(effectiveProvider.baseUrl, "/responses");
            const upstream = await fetchWithRetry(upstreamUrl, {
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
            await handleUpstreamAnthropic(body, effectiveProvider, res, stream, ctx);
            return;
          case "google-generative-ai":
          case "google-interactions":
          case "google-vertex":
            await handleUpstreamGemini(body, effectiveProvider, res, stream, ctx);
            return;
          default:
            await handleUpstreamOpenAIChat(body, effectiveProvider, res, stream, ctx);
            return;
        }
      } catch (err) {
        console.error(`[gateway] upstream request failed:`, err);
        if (!res.headersSent) {
          sendJson(res, 502, { error: { message: formatGatewayErrorMessage(err, "Gateway upstream error") } });
        } else {
          res.end();
        }
        return;
      }
    }

    sendJson(res, 405, { error: { message: `Method not allowed: ${req.method}` } });
  });

  // Never drop long-running reasoning SSE responses on Node's default request timeout
  server.requestTimeout = 0;
  server.headersTimeout = 60_000;
  server.keepAliveTimeout = 65_000;

  return {
    server,
    piRuntime,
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
    console.log(JSON.stringify({ ready: true, host, port: bound, piAiVersion: "1.10.0" }));
  });
}
