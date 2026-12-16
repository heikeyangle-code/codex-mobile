/**
 * OpenAI Responses API (`/v1/responses`) <-> Multi-Provider Protocol Translator
 * for Codex for Android Channel B (Extended Providers).
 *
 * Complete Codex `rust-v0.177.4` compatibility:
 *  - Flattens & reversibly routes ALL Codex tool types: `function`, `namespace`
 *    (multi-agent sub-agents, MCP servers, request_permissions, message_user),
 *    `custom` (freeform tools like `apply_patch`), and hosted `web_search`.
 *  - Lossless reasoning / thinking round-trip across multi-turn tool calls:
 *    - OpenAI Chat Completions (`reasoning_content` for DeepSeek, Kimi, GLM, Qwen)
 *    - Anthropic Messages (`thinking` + cryptographic `signature`)
 *    - Google Gemini (`thought` + `thoughtSignature` + exact function name matching)
 *  - Strict message coalescing (no consecutive same-role turns) & multimodal tool outputs.
 */

const REASONING_ENVELOPE_PREFIX = "cb_rs_v1:";
export const GATEWAY_WEB_SEARCH_TOOL = "codex_web_search";
export const GATEWAY_WEB_OPEN_TOOL = "codex_web_open";

export function parseDataUri(url) {
  if (typeof url !== "string" || !url.startsWith("data:")) return null;
  const comma = url.indexOf(",");
  if (comma < 0) return null;
  const meta = url.slice(5, comma);
  const data = url.slice(comma + 1);
  const mediaType = meta.split(";")[0] || "image/png";
  return { mediaType, data };
}

export function encodeReasoningEnvelope(meta) {
  if (!meta) return null;
  const payload = {};
  if (typeof meta.text === "string" && meta.text.length > 0) payload.t = meta.text;
  if (typeof meta.signature === "string" && meta.signature.length > 0) payload.s = meta.signature;
  if (typeof meta.thoughtSignature === "string" && meta.thoughtSignature.length > 0) {
    payload.g = meta.thoughtSignature;
  }
  if (Object.keys(payload).length === 0) return null;
  return REASONING_ENVELOPE_PREFIX + Buffer.from(JSON.stringify(payload), "utf8").toString("base64url");
}

export function decodeReasoningEnvelope(raw) {
  if (typeof raw !== "string" || !raw.startsWith(REASONING_ENVELOPE_PREFIX)) return null;
  try {
    const json = Buffer.from(raw.slice(REASONING_ENVELOPE_PREFIX.length), "base64url").toString("utf8");
    const parsed = JSON.parse(json);
    return {
      text: typeof parsed?.t === "string" ? parsed.t : "",
      signature: typeof parsed?.s === "string" ? parsed.s : null,
      thoughtSignature: typeof parsed?.g === "string" ? parsed.g : null,
    };
  } catch {
    return null;
  }
}

function sanitizeWireToolName(raw, usedNames) {
  let clean = String(raw || "tool").replace(/[^a-zA-Z0-9_-]/g, "_");
  if (!/^[a-zA-Z_]/.test(clean)) clean = `t_${clean}`;
  if (clean.length > 60) {
    let hash = 0;
    for (let i = 0; i < raw.length; i++) hash = ((hash << 5) - hash + raw.charCodeAt(i)) | 0;
    const suffix = Math.abs(hash).toString(36).slice(0, 6);
    clean = `${clean.slice(0, 52)}_${suffix}`;
  }
  let candidate = clean;
  let counter = 2;
  while (usedNames.has(candidate)) {
    candidate = `${clean.slice(0, 58)}_${counter++}`;
  }
  usedNames.add(candidate);
  return candidate;
}

function canonicalToolKey(namespace, name) {
  const ns = typeof namespace === "string" && namespace && namespace !== "functions" ? namespace : "";
  return `${ns}::${name || ""}`;
}

/**
 * Builds a complete, reversible tool catalog from a Responses API request `body.tools`.
 * Flattens `namespace` tools, wraps `custom` freeform tools, and exposes gateway-backed
 * `web_search` tools whenever Codex requests `{ type: "web_search" }`.
 */
export function buildToolCatalog(body) {
  const functions = [];
  const wireToRoute = new Map();
  const canonicalToWire = new Map();
  const usedNames = new Set();
  let webSearchRequested = false;
  let externalWebAccess = true;

  const registerTool = ({ namespace = null, name, description = "", parameters, kind = "function", isGatewayWebTool = false }) => {
    if (!name || typeof name !== "string") return;
    const ns = typeof namespace === "string" && namespace && namespace !== "functions" ? namespace : null;
    const rawWire = ns ? `${ns}__${name}` : name;
    const wireName = sanitizeWireToolName(rawWire, usedNames);
    const route = { wireName, namespace: ns, name, kind, isGatewayWebTool };
    wireToRoute.set(wireName, route);
    canonicalToWire.set(canonicalToolKey(ns, name), wireName);
    if (!ns && !canonicalToWire.has(canonicalToolKey(null, name))) {
      canonicalToWire.set(canonicalToolKey(null, name), wireName);
    }
    functions.push({
      name: wireName,
      description: description || "",
      parameters: parameters && typeof parameters === "object" ? parameters : { type: "object", properties: {} },
    });
  };

  if (Array.isArray(body?.tools)) {
    for (const t of body.tools) {
      if (!t || typeof t !== "object") continue;

      if (t.type === "function") {
        const fn = t.function && typeof t.function === "object" ? t.function : t;
        if (typeof fn.name === "string" && fn.name.trim()) {
          registerTool({
            namespace: fn.namespace || null,
            name: fn.name.trim(),
            description: fn.description || "",
            parameters: fn.parameters,
            kind: "function",
          });
        }
        continue;
      }

      if (t.type === "custom" && typeof t.name === "string" && t.name.trim()) {
        const cleanName = t.name.trim();
        const formatNote = t.format?.syntax ? ` (format: ${t.format.syntax})` : "";
        const customHint = cleanName === "exec"
          ? "Pass the raw JavaScript code directly in the `input` string (no markdown code fences)."
          : cleanName === "apply_patch"
            ? "Pass the raw `*** Begin Patch ... *** End Patch` text directly in the `input` string."
            : "Pass the complete raw tool input string in the `input` argument.";
        registerTool({
          namespace: t.namespace || null,
          name: cleanName,
          description: `${t.description || ""}${formatNote}\n${customHint}`.trim(),
          parameters: {
            type: "object",
            properties: {
              input: {
                type: "string",
                description: "Exact raw payload text for this freeform tool.",
              },
            },
            required: ["input"],
          },
          kind: "custom",
        });
        continue;
      }

      if (t.type === "namespace" && Array.isArray(t.tools)) {
        const nsName = typeof t.name === "string" ? t.name.trim() : "";
        const nsPrefix = typeof t.description === "string" && t.description.trim() ? `[${nsName}] ${t.description.trim()}\n` : "";
        for (const member of t.tools) {
          if (!member || typeof member !== "object") continue;
          if (member.type === "function" && typeof member.name === "string" && member.name.trim()) {
            registerTool({
              namespace: nsName || null,
              name: member.name.trim(),
              description: `${nsPrefix}${member.description || ""}`.trim(),
              parameters: member.parameters,
              kind: "function",
            });
          } else if (member.type === "custom" && typeof member.name === "string" && member.name.trim()) {
            registerTool({
              namespace: nsName || null,
              name: member.name.trim(),
              description: `${nsPrefix}${member.description || ""}\nPass raw payload in \`input\`.`.trim(),
              parameters: {
                type: "object",
                properties: {
                  input: { type: "string", description: "Exact raw payload text for this freeform tool." },
                },
                required: ["input"],
              },
              kind: "custom",
            });
          }
        }
        continue;
      }

      if (t.type === "local_shell" || t.type === "shell") {
        registerTool({
          name: t.name || "local_shell",
          description: t.description || "Execute a local shell command in the workspace.",
          parameters: t.parameters || {
            type: "object",
            properties: {
              command: { type: "array", items: { type: "string" }, description: "Command argv to execute" },
              workdir: { type: "string", description: "Working directory" },
              timeout_ms: { type: "integer", description: "Timeout in milliseconds" },
            },
            required: ["command"],
          },
          kind: "function",
        });
        continue;
      }

      if (t.type === "tool_search") {
        registerTool({
          namespace: t.namespace || null,
          name: typeof t.name === "string" && t.name.trim() ? t.name.trim() : "tool_search",
          description:
            t.description ||
            "Search available deferred tools by keyword or capability to load their full definitions.",
          parameters: t.parameters || {
            type: "object",
            properties: {
              query: { type: "string", description: "Search query matching tool names or descriptions" },
              limit: { type: "integer", description: "Maximum number of tools to return" },
            },
            required: ["query"],
          },
          kind: "function",
        });
        continue;
      }

      if (t.type === "web_search" || t.type === "web_search_preview") {
        webSearchRequested = true;
        if (t.external_web_access === false) externalWebAccess = false;
      }
    }
  }

  if (webSearchRequested) {
    registerTool({
      name: GATEWAY_WEB_SEARCH_TOOL,
      description:
        "Search the live web for up-to-date information, documentation, news, or facts. Returns titles, URLs, and snippets.",
      parameters: {
        type: "object",
        properties: {
          query: { type: "string", description: "Search query keywords" },
          max_results: { type: "integer", description: "Number of results to return (default 6, max 10)" },
        },
        required: ["query"],
      },
      kind: "function",
      isGatewayWebTool: true,
    });
    registerTool({
      name: GATEWAY_WEB_OPEN_TOOL,
      description: "Fetch and read the main text content of a web page URL found via web search.",
      parameters: {
        type: "object",
        properties: {
          url: { type: "string", description: "Full http:// or https:// URL to read" },
        },
        required: ["url"],
      },
      kind: "function",
      isGatewayWebTool: true,
    });
  }

  return {
    functions,
    wireToRoute,
    canonicalToWire,
    webSearchRequested,
    externalWebAccess,
    resolveWireName(namespace, name) {
      const hit = canonicalToWire.get(canonicalToolKey(namespace, name));
      if (hit) return hit;
      const plain = canonicalToWire.get(canonicalToolKey(null, name));
      if (plain) return plain;
      return namespace && namespace !== "functions" ? `${namespace}__${name}` : name || "tool";
    },
  };
}

/**
 * Backwards-compatible helper returning flattened callable tools.
 */
export function extractFunctionTools(body) {
  return buildToolCatalog(body).functions;
}

function normalizeToolOutputPayload(rawOutput) {
  if (typeof rawOutput === "string") {
    return { text: rawOutput, images: [] };
  }
  if (Array.isArray(rawOutput)) {
    const textParts = [];
    const images = [];
    for (const part of rawOutput) {
      if (!part || typeof part !== "object") {
        if (typeof part === "string") textParts.push(part);
        continue;
      }
      if (part.type === "input_text" || part.type === "output_text" || part.type === "text") {
        if (typeof part.text === "string") textParts.push(part.text);
      } else if (part.type === "input_image" || part.type === "image_url") {
        const url = typeof part.image_url === "string" ? part.image_url : part.image_url?.url || part.url || "";
        if (url) images.push({ url, detail: part.detail || part.image_url?.detail });
      } else {
        textParts.push(JSON.stringify(part));
      }
    }
    return {
      text: textParts.join("\n") || (images.length > 0 ? `[${images.length} image(s) attached]` : ""),
      images,
    };
  }
  if (rawOutput && typeof rawOutput === "object") {
    if (typeof rawOutput.content === "string") return { text: rawOutput.content, images: [] };
    if (Array.isArray(rawOutput.content_items)) return normalizeToolOutputPayload(rawOutput.content_items);
    return { text: JSON.stringify(rawOutput), images: [] };
  }
  return { text: String(rawOutput ?? ""), images: [] };
}

function extractReasoningFromItem(item) {
  const fromEnvelope = decodeReasoningEnvelope(item.encrypted_content);
  const parts = [];
  if (fromEnvelope?.text) {
    parts.push(fromEnvelope.text);
  } else {
    if (Array.isArray(item.content)) {
      for (const c of item.content) {
        if (c && typeof c.text === "string" && c.text) parts.push(c.text);
      }
    }
    if (parts.length === 0 && Array.isArray(item.summary)) {
      for (const s of item.summary) {
        if (s && typeof s.text === "string" && s.text) parts.push(s.text);
      }
    }
  }
  return {
    text: parts.join("\n"),
    signature: fromEnvelope?.signature || null,
    thoughtSignature: fromEnvelope?.thoughtSignature || null,
  };
}

/**
 * Normalize Responses API `input` (string or item array) + `instructions` into
 * canonical messages preserving reasoning, images, namespaced/custom tool calls, and results.
 */
export function normalizeResponsesInput(body, toolCatalog = null, reasoningCache = null) {
  const catalog = toolCatalog || buildToolCatalog(body);
  const messages = [];
  if (typeof body.instructions === "string" && body.instructions.trim()) {
    messages.push({ role: "system", parts: [{ type: "text", text: body.instructions }] });
  }

  const rawInput = body.input;
  if (typeof rawInput === "string") {
    messages.push({ role: "user", parts: [{ type: "text", text: rawInput }] });
    return messages;
  }
  if (!Array.isArray(rawInput)) return messages;

  for (const item of rawInput) {
    if (!item || typeof item !== "object") continue;

    if (item.type === "reasoning") {
      const r = extractReasoningFromItem(item);
      if (r.text || r.signature || r.thoughtSignature) {
        messages.push({
          role: "assistant_reasoning",
          text: r.text,
          signature: r.signature,
          thoughtSignature: r.thoughtSignature,
        });
      }
      continue;
    }

    if (item.type === "function_call") {
      const callId = String(item.call_id || item.id || `call_${messages.length}`).trim() || `call_${messages.length}`;
      const wireName = catalog.resolveWireName(item.namespace, item.name);
      const cached = reasoningCache?.get(callId) || null;
      messages.push({
        role: "assistant_tool_call",
        callId,
        name: wireName,
        arguments: typeof item.arguments === "string" ? item.arguments : JSON.stringify(item.arguments ?? {}),
        cachedReasoning: cached,
      });
      continue;
    }

    if (item.type === "custom_tool_call") {
      const callId = String(item.call_id || item.id || `call_${messages.length}`).trim() || `call_${messages.length}`;
      const wireName = catalog.resolveWireName(item.namespace, item.name);
      const cached = reasoningCache?.get(callId) || null;
      messages.push({
        role: "assistant_tool_call",
        callId,
        name: wireName,
        arguments: JSON.stringify({ input: typeof item.input === "string" ? item.input : String(item.input ?? "") }),
        cachedReasoning: cached,
      });
      continue;
    }

    if (item.type === "local_shell_call") {
      const callId = String(item.call_id || item.id || `call_${messages.length}`).trim() || `call_${messages.length}`;
      const wireName = catalog.resolveWireName(null, "local_shell");
      const cached = reasoningCache?.get(callId) || null;
      const actionPayload = item.action && typeof item.action === "object" ? item.action : {};
      messages.push({
        role: "assistant_tool_call",
        callId,
        name: wireName,
        arguments: JSON.stringify(actionPayload),
        cachedReasoning: cached,
      });
      continue;
    }

    if (item.type === "mcp_call") {
      const callId = String(item.call_id || item.id || `call_${messages.length}`).trim() || `call_${messages.length}`;
      const wireName = catalog.resolveWireName(item.server_label || item.namespace || null, item.name || "mcp_call");
      const cached = reasoningCache?.get(callId) || null;
      messages.push({
        role: "assistant_tool_call",
        callId,
        name: wireName,
        arguments: typeof item.arguments === "string" ? item.arguments : JSON.stringify(item.arguments ?? {}),
        cachedReasoning: cached,
      });
      continue;
    }

    if (
      item.type === "function_call_output" ||
      item.type === "custom_tool_call_output" ||
      item.type === "local_shell_call_output" ||
      item.type === "mcp_call_output"
    ) {
      const norm = normalizeToolOutputPayload(item.output);
      messages.push({
        role: "tool",
        callId: String(item.call_id || item.id || "").trim(),
        output: norm.text,
        images: norm.images,
      });
      continue;
    }

    if (item.type === "tool_search_call") {
      const callId = String(item.call_id || item.id || `ts_${Date.now()}`).trim();
      const argsObj = item.arguments && typeof item.arguments === "object" ? item.arguments : {};
      const argsStr = typeof item.arguments === "string" ? item.arguments : JSON.stringify(argsObj);
      messages.push({
        role: "assistant_tool_call",
        callId,
        name: "tool_search",
        arguments: argsStr,
        cachedReasoning: null,
      });
      continue;
    }

    if (item.type === "tool_search_output") {
      const callId = String(item.call_id || item.id || "").trim();
      const toolsJson = Array.isArray(item.tools)
        ? JSON.stringify(item.tools)
        : typeof item.output === "string"
          ? item.output
          : JSON.stringify(item.output ?? []);
      if (callId) {
        messages.push({
          role: "tool",
          callId,
          output: toolsJson,
          images: [],
        });
      }
      continue;
    }

    if (
      item.type === "web_search_call" ||
      item.type === "compaction" ||
      item.type === "image_generation_call" ||
      item.type === "configuration_update"
    ) {
      continue;
    }

    const role = item.role || "user";
    const parts = [];
    if (typeof item.content === "string") {
      parts.push({ type: "text", text: item.content });
    } else if (Array.isArray(item.content)) {
      for (const p of item.content) {
        if (!p || typeof p !== "object") continue;
        if (p.type === "input_text" || p.type === "output_text" || p.type === "text") {
          if (typeof p.text === "string") parts.push({ type: "text", text: p.text });
        } else if (p.type === "input_image" || p.type === "image_url") {
          const url = typeof p.image_url === "string" ? p.image_url : p.image_url?.url || p.url || "";
          if (url) parts.push({ type: "image", url, detail: p.detail || p.image_url?.detail });
        }
      }
    }
    if (parts.length > 0) {
      messages.push({ role: role === "developer" ? "system" : role, parts });
    }
  }
  return sanitizeNormalizedTranscript(messages);
}

/**
 * Enforces strict multi-provider tool-calling transcript invariants on normalized items:
 *  1. Every `tool` result is paired strictly with its owning preceding `assistant_tool_call`.
 *  2. If Codex interleaved `user` or mid-conversation `system`/`developer` items between an
 *     assistant's tool calls and their tool outputs, all matching tool outputs are hoisted
 *     immediately after that assistant turn and the interleaved items follow cleanly after.
 *  3. Duplicate tool outputs for the same `callId` are deduplicated.
 *  4. Unmatched `assistant_tool_call`s receive a synthetic `"(no tool output)"` tool result
 *     immediately after their assistant turn so strict OpenAI/Anthropic/Gemini APIs never reject.
 *  5. Truly orphaned `tool` outputs (no matching preceding `assistant_tool_call`, e.g. after
 *     history truncation/compaction) are safely converted into a `user` text note instead of
 *     emitting an illegal `role: "tool"` message.
 */
export function sanitizeNormalizedTranscript(items) {
  if (!Array.isArray(items) || items.length === 0) return [];

  // Phase 1: Group consecutive assistant items into atomic turns while keeping system/user/tool separate.
  const turns = [];
  const callOwner = new Map(); // callId -> turn index

  const getOrCreateAssistantTurn = () => {
    const prev = turns[turns.length - 1];
    if (prev && prev.kind === "assistant") return prev;
    const turn = { kind: "assistant", items: [], callIds: [], callIdSet: new Set() };
    turns.push(turn);
    return turn;
  };

  for (const item of items) {
    if (!item || typeof item !== "object") continue;
    if (
      item.role === "assistant_reasoning" ||
      item.role === "assistant_tool_call" ||
      item.role === "assistant"
    ) {
      const turn = getOrCreateAssistantTurn();
      const turnIdx = turns.length - 1;
      if (item.role === "assistant_tool_call") {
        let cid = String(item.callId || "").trim();
        if (!cid || callOwner.has(cid)) {
          cid = `call_${turnIdx}_${turn.callIds.length}`;
        }
        const fixed = cid === item.callId ? item : { ...item, callId: cid };
        turn.items.push(fixed);
        turn.callIds.push(cid);
        turn.callIdSet.add(cid);
        callOwner.set(cid, turnIdx);
      } else {
        turn.items.push(item);
      }
      continue;
    }

    if (item.role === "tool") {
      turns.push({ kind: "tool", item });
      continue;
    }

    turns.push({ kind: "other", item });
  }

  // Phase 2: Route every tool result directly to its owning assistant turn (or mark orphaned).
  const resultsByTurn = new Map(); // turnIdx -> Map<callId, item>
  const orphanIndices = new Set();

  for (let i = 0; i < turns.length; i++) {
    const t = turns[i];
    if (t.kind !== "tool") continue;
    const cid = String(t.item.callId || "").trim();
    const ownerIdx = cid ? callOwner.get(cid) : undefined;
    if (ownerIdx !== undefined && ownerIdx < i) {
      let bucket = resultsByTurn.get(ownerIdx);
      if (!bucket) {
        bucket = new Map();
        resultsByTurn.set(ownerIdx, bucket);
      }
      // Keep first valid result (or overwrite empty placeholder with non-empty)
      if (!bucket.has(cid) || (!bucket.get(cid).output && t.item.output)) {
        bucket.set(cid, t.item);
      }
    } else {
      orphanIndices.add(i);
    }
  }

  // Phase 3: Emit cleanly ordered items where EVERY assistant tool-call batch is IMMEDIATELY
  // followed by ALL of its tool results (in call order), never interrupted by user/system items.
  const out = [];
  for (let i = 0; i < turns.length; i++) {
    const t = turns[i];
    if (t.kind === "assistant") {
      for (const sub of t.items) out.push(sub);
      if (t.callIds.length > 0) {
        const bucket = resultsByTurn.get(i) || new Map();
        for (const cid of t.callIds) {
          const hit = bucket.get(cid);
          if (hit) {
            out.push(hit);
          } else {
            out.push({
              role: "tool",
              callId: cid,
              output: "(no tool output)",
              images: [],
            });
          }
        }
      }
      continue;
    }

    if (t.kind === "tool") {
      if (!orphanIndices.has(i)) continue; // already emitted immediately after its owner assistant turn
      // Convert truly orphaned tool output into a safe user text/image note
      const parts = [];
      const text = String(t.item.output || "").trim();
      const label = t.item.callId ? `[Previous tool output (${t.item.callId})]` : "[Previous tool output]";
      parts.push({ type: "text", text: text ? `${label}\n${text}` : `${label}\n(empty)` });
      if (Array.isArray(t.item.images)) {
        for (const img of t.item.images) {
          if (img?.url) parts.push({ type: "image", url: img.url, detail: img.detail });
        }
      }
      out.push({ role: "user", parts });
      continue;
    }

    out.push(t.item);
  }

  return out;
}

// ============================================================================
// JSON Schema Sanitizer for Gemini
// ============================================================================

export function sanitizeGeminiSchema(schema) {
  if (!schema || typeof schema !== "object") return { type: "OBJECT", properties: {} };
  if (Array.isArray(schema)) return schema.map(sanitizeGeminiSchema);

  const out = {};
  if (typeof schema.type === "string") {
    out.type = schema.type;
  } else if (Array.isArray(schema.type)) {
    const nonNull = schema.type.find((t) => t !== "null");
    if (nonNull) out.type = nonNull;
    if (schema.type.includes("null")) out.nullable = true;
  }
  if (typeof schema.description === "string") out.description = schema.description;
  if (Array.isArray(schema.enum)) out.enum = schema.enum.filter((v) => v !== null);
  if (Array.isArray(schema.required)) out.required = schema.required;
  if (schema.properties && typeof schema.properties === "object") {
    out.properties = {};
    for (const [k, v] of Object.entries(schema.properties)) {
      out.properties[k] = sanitizeGeminiSchema(v);
    }
  }
  if (schema.items) {
    out.items = sanitizeGeminiSchema(schema.items);
  }
  if (!out.type) {
    if (out.properties) out.type = "object";
    else if (out.items) out.type = "array";
    else out.type = "string";
  }
  return out;
}

// ============================================================================
// Upstream Request Builders
// ============================================================================

export function buildOpenAIChatRequest(body, provider = {}, options = {}) {
  const compat = provider.compat || {};
  const catalog = options.toolCatalog || buildToolCatalog(body);
  const normalized = normalizeResponsesInput(body, catalog, options.reasoningCache || null);
  const messages = [];

  let pendingReasoning = "";
  let pendingToolImages = [];

  const flushPendingToolImages = () => {
    if (pendingToolImages.length === 0) return;
    const content = [
      { type: "text", text: "Attached image(s) from tool result:" },
      ...pendingToolImages.map((img) => ({
        type: "image_url",
        image_url: { url: img.url, ...(img.detail ? { detail: img.detail } : {}) },
      })),
    ];
    pendingToolImages = [];
    messages.push({ role: "user", content });
  };

  const ensureAssistantMessage = () => {
    const prev = messages[messages.length - 1];
    if (prev && prev.role === "assistant") return prev;
    const created = { role: "assistant", content: null };
    messages.push(created);
    return created;
  };

  for (const m of normalized) {
    if (m.role !== "tool") {
      flushPendingToolImages();
    }

    if (m.role === "assistant_reasoning") {
      if (m.text) {
        pendingReasoning = pendingReasoning ? `${pendingReasoning}\n${m.text}` : m.text;
      }
      continue;
    }

    if (m.role === "assistant_tool_call") {
      const tc = {
        id: m.callId,
        type: "function",
        function: { name: m.name, arguments: m.arguments || "{}" },
      };
      const asst = ensureAssistantMessage();
      if (!Array.isArray(asst.tool_calls)) asst.tool_calls = [];
      asst.tool_calls.push(tc);
      const rc = pendingReasoning || m.cachedReasoning?.text || "";
      if (rc) {
        asst.reasoning_content = asst.reasoning_content ? `${asst.reasoning_content}\n${rc}` : rc;
        pendingReasoning = "";
      }
      continue;
    }

    if (m.role === "tool") {
      pendingReasoning = "";
      messages.push({
        role: "tool",
        tool_call_id: m.callId,
        content: m.output || "(no tool output)",
      });
      if (Array.isArray(m.images) && m.images.length > 0) {
        for (const img of m.images) {
          if (img?.url) pendingToolImages.push(img);
        }
      }
      continue;
    }

    if (m.role === "assistant") {
      const text = m.parts.filter((p) => p.type === "text").map((p) => p.text).join("\n");
      const asst = ensureAssistantMessage();
      if (text) {
        asst.content = typeof asst.content === "string" && asst.content ? `${asst.content}\n${text}` : text;
      }
      if (pendingReasoning) {
        asst.reasoning_content = asst.reasoning_content
          ? `${asst.reasoning_content}\n${pendingReasoning}`
          : pendingReasoning;
        pendingReasoning = "";
      }
      continue;
    }

    // User / system message resets any dangling reasoning buffer
    pendingReasoning = "";
    const role = m.role === "system" && compat.supportsDeveloperRole === true ? "developer" : m.role;
    const hasImages = m.parts.some((p) => p.type === "image");
    if (!hasImages) {
      messages.push({ role, content: m.parts.map((p) => p.text).join("\n") });
    } else {
      messages.push({
        role,
        content: m.parts.map((p) =>
          p.type === "image"
            ? { type: "image_url", image_url: { url: p.url, ...(p.detail ? { detail: p.detail } : {}) } }
            : { type: "text", text: p.text },
        ),
      });
    }
  }
  flushPendingToolImages();

  // Thinking-mode safety: DeepSeek/Kimi/GLM/Qwen thinking endpoints reject tool-calling
  // assistant turns that omit `reasoning_content`. Ensure it's present whenever thinking
  // mode is active or explicitly requested on retry.
  const modelIdLower = String(body.model || "").toLowerCase();
  const likelyThinkingModel =
    provider.modelReasoning === true ||
    compat.thinkingFormat === "qwen" ||
    compat.thinkingFormat === "zai" ||
    compat.thinkingFormat === "deepseek" ||
    modelIdLower.includes("reasoner") ||
    modelIdLower.includes("thinking") ||
    modelIdLower.includes("deepseek") ||
    modelIdLower.includes("kimi-k2") ||
    modelIdLower.includes("glm-4") ||
    modelIdLower.includes("qwen3");

  const ensureReasoningField = options.forceReasoningContent === true || likelyThinkingModel;
  if (ensureReasoningField && options.stripReasoningContent !== true) {
    for (const msg of messages) {
      if (msg.role === "assistant" && Array.isArray(msg.tool_calls) && msg.reasoning_content === undefined) {
        msg.reasoning_content = "";
      }
    }
  } else if (options.stripReasoningContent === true) {
    for (const msg of messages) {
      if (msg.role === "assistant" && "reasoning_content" in msg) {
        delete msg.reasoning_content;
      }
    }
  }

  const req = {
    model: body.model,
    messages,
    stream: body.stream !== false,
  };
  if (req.stream && compat.supportsUsageInStreaming !== false) {
    req.stream_options = { include_usage: true };
  }
  const maxOut = body.max_output_tokens ?? body.max_tokens;
  if (typeof maxOut === "number" && maxOut > 0) {
    const field = compat.maxTokensField || "max_tokens";
    req[field] = maxOut;
  }
  if (typeof body.temperature === "number") req.temperature = body.temperature;

  const allowReasoningParam =
    compat.supportsReasoningEffort === true ||
    (provider.modelReasoning === true && compat.supportsReasoningEffort !== false) ||
    compat.thinkingFormat === "qwen" ||
    compat.thinkingFormat === "zai";
  if (body.reasoning?.effort && body.reasoning.effort !== "none" && allowReasoningParam) {
    if (compat.thinkingFormat === "qwen" || compat.thinkingFormat === "zai") {
      req.enable_thinking = true;
    } else {
      req.reasoning_effort = body.reasoning.effort;
    }
  }

  if (catalog.functions.length > 0) {
    req.tools = catalog.functions.map((fn) => ({
      type: "function",
      function: { name: fn.name, description: fn.description, parameters: fn.parameters },
    }));
  }
  return req;
}

export function buildAnthropicRequest(body, provider = {}, options = {}) {
  const catalog = options.toolCatalog || buildToolCatalog(body);
  const normalized = normalizeResponsesInput(body, catalog, options.reasoningCache || null);
  const systemParts = [];
  const messages = [];

  const pushBlocks = (role, blocks) => {
    if (!blocks || blocks.length === 0) return;
    const prev = messages[messages.length - 1];
    if (prev && prev.role === role) {
      prev.content.push(...blocks);
    } else {
      messages.push({ role, content: [...blocks] });
    }
  };

  for (const m of normalized) {
    if (m.role === "system") {
      systemParts.push(m.parts.map((p) => p.text).join("\n"));
      continue;
    }
    if (m.role === "assistant_reasoning") {
      if (m.text && m.signature) {
        pushBlocks("assistant", [{ type: "thinking", thinking: m.text, signature: m.signature }]);
      }
      continue;
    }
    if (m.role === "assistant_tool_call") {
      let inputObj = {};
      try {
        inputObj = JSON.parse(m.arguments || "{}");
      } catch {
        inputObj = {};
      }
      const blocks = [];
      const prev = messages[messages.length - 1];
      const hasThinkingAlready = prev?.role === "assistant" && prev.content.some((b) => b.type === "thinking");
      if (!hasThinkingAlready && m.cachedReasoning?.text && m.cachedReasoning?.signature) {
        blocks.push({
          type: "thinking",
          thinking: m.cachedReasoning.text,
          signature: m.cachedReasoning.signature,
        });
      }
      blocks.push({ type: "tool_use", id: m.callId, name: m.name, input: inputObj });
      pushBlocks("assistant", blocks);
      continue;
    }
    if (m.role === "tool") {
      let content = m.output;
      if (Array.isArray(m.images) && m.images.length > 0) {
        content = [
          ...(m.output ? [{ type: "text", text: m.output }] : []),
          ...m.images.map((img) => {
            const parsed = parseDataUri(img.url);
            return parsed
              ? { type: "image", source: { type: "base64", media_type: parsed.mediaType, data: parsed.data } }
              : { type: "image", source: { type: "url", url: img.url } };
          }),
        ];
      }
      pushBlocks("user", [{ type: "tool_result", tool_use_id: m.callId, content }]);
      continue;
    }
    const content = m.parts.map((p) => {
      if (p.type === "image") {
        const parsed = parseDataUri(p.url);
        if (parsed) {
          return {
            type: "image",
            source: { type: "base64", media_type: parsed.mediaType, data: parsed.data },
          };
        }
        return { type: "image", source: { type: "url", url: p.url } };
      }
      return { type: "text", text: p.text };
    });
    pushBlocks(m.role === "assistant" ? "assistant" : "user", content);
  }

  const req = {
    model: body.model,
    max_tokens: body.max_output_tokens || body.max_tokens || 16384,
    stream: body.stream !== false,
    messages,
  };
  if (systemParts.length > 0) req.system = systemParts.join("\n\n");
  if (typeof body.temperature === "number") req.temperature = body.temperature;
  if (body.reasoning?.effort && body.reasoning.effort !== "none" && provider.compat?.supportsReasoningEffort !== false) {
    const budgetByEffort = { minimal: 1024, low: 2048, medium: 6144, high: 12288, xhigh: 24576, max: 32768 };
    const budget = budgetByEffort[body.reasoning.effort] || 4096;
    if (req.max_tokens <= budget) req.max_tokens = budget + 4096;
    req.thinking = { type: "enabled", budget_tokens: budget };
    // Anthropic forbids custom temperature when extended thinking is enabled
    delete req.temperature;
  }
  if (catalog.functions.length > 0) {
    req.tools = catalog.functions.map((fn) => ({
      name: fn.name,
      description: fn.description,
      input_schema: fn.parameters,
    }));
  }
  return req;
}

export function buildGeminiRequest(body, _provider = {}, options = {}) {
  const catalog = options.toolCatalog || buildToolCatalog(body);
  const normalized = normalizeResponsesInput(body, catalog, options.reasoningCache || null);
  const systemParts = [];
  const contents = [];
  const callIdToName = new Map();

  const pushParts = (role, parts) => {
    if (!parts || parts.length === 0) return;
    const prev = contents[contents.length - 1];
    if (prev && prev.role === role) {
      prev.parts.push(...parts);
    } else {
      contents.push({ role, parts: [...parts] });
    }
  };

  let pendingThoughtSig = null;

  for (const m of normalized) {
    if (m.role === "system") {
      systemParts.push(m.parts.map((p) => p.text).join("\n"));
      continue;
    }
    if (m.role === "assistant_reasoning") {
      if (m.thoughtSignature) pendingThoughtSig = m.thoughtSignature;
      continue;
    }
    if (m.role === "assistant_tool_call") {
      callIdToName.set(m.callId, m.name);
      let args = {};
      try {
        args = JSON.parse(m.arguments || "{}");
      } catch {
        args = {};
      }
      const part = { functionCall: { name: m.name, args } };
      const sig = pendingThoughtSig || m.cachedReasoning?.thoughtSignature;
      if (sig) {
        part.thoughtSignature = sig;
        pendingThoughtSig = null;
      }
      pushParts("model", [part]);
      continue;
    }
    if (m.role === "tool") {
      const fnName = callIdToName.get(m.callId) || m.callId || "tool";
      const parts = [{ functionResponse: { name: fnName, response: { result: m.output } } }];
      if (Array.isArray(m.images)) {
        for (const img of m.images) {
          const parsed = parseDataUri(img.url);
          if (parsed) parts.push({ inlineData: { mimeType: parsed.mediaType, data: parsed.data } });
        }
      }
      pushParts("user", parts);
      continue;
    }
    pendingThoughtSig = null;
    const parts = m.parts.map((p) => {
      if (p.type === "image") {
        const parsed = parseDataUri(p.url);
        if (parsed) {
          return { inlineData: { mimeType: parsed.mediaType, data: parsed.data } };
        }
        return { text: `[image: ${p.url}]` };
      }
      return { text: p.text };
    });
    pushParts(m.role === "assistant" ? "model" : "user", parts);
  }

  const req = { contents };
  if (systemParts.length > 0) {
    req.systemInstruction = { parts: [{ text: systemParts.join("\n\n") }] };
  }
  const generationConfig = {};
  if (typeof body.temperature === "number") generationConfig.temperature = body.temperature;
  if (typeof body.max_output_tokens === "number" && body.max_output_tokens > 0) {
    generationConfig.maxOutputTokens = body.max_output_tokens;
  }
  if (Object.keys(generationConfig).length > 0) req.generationConfig = generationConfig;

  if (catalog.functions.length > 0) {
    req.tools = [
      {
        functionDeclarations: catalog.functions.map((fn) => ({
          name: fn.name,
          description: fn.description,
          parameters: sanitizeGeminiSchema(fn.parameters),
        })),
      },
    ];
  }
  return req;
}

// ============================================================================
// Incremental Responses API SSE Emitter (supports reasoning, messages,
// function_call with namespace, custom_tool_call, and web_search_call)
// ============================================================================

export class ResponsesSseEmitter {
  constructor(res, { responseId, model, toolCatalog = null, reasoningCache = null }) {
    this.res = res;
    this.responseId = responseId;
    this.model = model;
    this.toolCatalog = toolCatalog;
    this.reasoningCache = reasoningCache;
    this.seq = 0;
    this.outputItems = [];
    this.messageItem = null;
    this.reasoningItem = null;
    this.toolCalls = new Map();
    this.usage = { input_tokens: 0, output_tokens: 0, total_tokens: 0 };
    this.started = false;
    this.finished = false;
    this.signature = null;
    this.thoughtSignature = null;
  }

  emit(eventType, payload) {
    if (this.finished) return;
    const framed = { type: eventType, sequence_number: this.seq++, ...payload };
    this.res.write(`event: ${eventType}\ndata: ${JSON.stringify(framed)}\n\n`);
  }

  writeKeepalive() {
    if (this.finished || !this.started) return;
    try {
      this.res.write(": keepalive\n\n");
    } catch {
      // socket already closed
    }
  }

  start() {
    if (this.started) return;
    this.started = true;
    const base = {
      id: this.responseId,
      object: "response",
      status: "in_progress",
      model: this.model,
      output: [],
    };
    this.emit("response.created", { response: base });
    this.emit("response.in_progress", { response: base });
  }

  setReasoningSignature(sig) {
    if (typeof sig === "string" && sig) this.signature = sig;
  }

  setThoughtSignature(sig) {
    if (typeof sig === "string" && sig) this.thoughtSignature = sig;
  }

  pushReasoningDelta(delta) {
    if (!delta) return;
    this.start();
    if (!this.reasoningItem) {
      const idx = this.outputItems.length;
      this.reasoningItem = {
        id: `rs_${this.responseId}_${idx}`,
        type: "reasoning",
        status: "in_progress",
        summary: [],
        text: "",
        outputIndex: idx,
      };
      this.outputItems.push(this.reasoningItem);
      this.emit("response.output_item.added", {
        output_index: idx,
        item: { id: this.reasoningItem.id, type: "reasoning", status: "in_progress", summary: [] },
      });
    }
    this.reasoningItem.text += delta;
    this.emit("response.reasoning_summary_text.delta", {
      item_id: this.reasoningItem.id,
      output_index: this.reasoningItem.outputIndex,
      summary_index: 0,
      delta,
    });
  }

  /**
   * Close out any active reasoning block cleanly (e.g. before a gateway-executed web search hop).
   */
  flushActiveReasoning() {
    if (!this.reasoningItem || this.reasoningItem.status === "completed") return;
    const item = this.reasoningItem;
    item.status = "completed";
    const encrypted = encodeReasoningEnvelope({
      text: item.text,
      signature: this.signature,
      thoughtSignature: this.thoughtSignature,
    });
    const doneItem = {
      id: item.id,
      type: "reasoning",
      status: "completed",
      summary: item.text ? [{ type: "summary_text", text: item.text }] : [],
      ...(encrypted ? { encrypted_content: encrypted } : {}),
    };
    item.doneItem = doneItem;
    this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
    this.reasoningItem = null;
  }

  /**
   * Emit a real Responses API `web_search_call` item so Codex Desktop / Android renders
   * the native Searching Web card and citations cleanly.
   */
  beginWebSearchCall(action) {
    this.start();
    this.flushActiveReasoning();
    const idx = this.outputItems.length;
    const entry = {
      id: `ws_${this.responseId}_${idx}`,
      type: "web_search_call",
      status: "in_progress",
      action,
      outputIndex: idx,
    };
    this.outputItems.push(entry);
    this.emit("response.output_item.added", {
      output_index: idx,
      item: { id: entry.id, type: "web_search_call", status: "in_progress", action },
    });
    return entry;
  }

  completeWebSearchCall(entry, actionOverride = null) {
    if (!entry || entry.status === "completed") return;
    entry.status = "completed";
    if (actionOverride) entry.action = actionOverride;
    const doneItem = {
      id: entry.id,
      type: "web_search_call",
      status: "completed",
      action: entry.action,
    };
    entry.doneItem = doneItem;
    this.emit("response.output_item.done", { output_index: entry.outputIndex, item: doneItem });
  }

  pushTextDelta(delta) {
    if (!delta) return;
    this.start();
    if (!this.messageItem) {
      const idx = this.outputItems.length;
      this.messageItem = {
        id: `msg_${this.responseId}_${idx}`,
        type: "message",
        role: "assistant",
        status: "in_progress",
        text: "",
        outputIndex: idx,
      };
      this.outputItems.push(this.messageItem);
      this.emit("response.output_item.added", {
        output_index: idx,
        item: {
          id: this.messageItem.id,
          type: "message",
          role: "assistant",
          status: "in_progress",
          content: [],
        },
      });
      this.emit("response.content_part.added", {
        item_id: this.messageItem.id,
        output_index: idx,
        content_index: 0,
        part: { type: "output_text", text: "", annotations: [] },
      });
    }
    this.messageItem.text += delta;
    this.emit("response.output_text.delta", {
      item_id: this.messageItem.id,
      output_index: this.messageItem.outputIndex,
      content_index: 0,
      delta,
    });
  }

  pushToolCallDelta({ key, callId, name, argsDelta }) {
    this.start();
    let entry = this.toolCalls.get(key);
    if (!entry) {
      const idx = this.outputItems.length;
      const route = name && this.toolCatalog ? this.toolCatalog.wireToRoute.get(name) : null;
      const isCustom = route?.kind === "custom";
      entry = {
        id: `${isCustom ? "ctc" : "fc"}_${this.responseId}_${idx}`,
        type: isCustom ? "custom_tool_call" : "function_call",
        call_id: callId || `call_${idx}`,
        wireName: name || "",
        name: route ? route.name : name || "",
        namespace: route?.namespace || null,
        arguments: "",
        status: "in_progress",
        outputIndex: idx,
      };
      this.toolCalls.set(key, entry);
      this.outputItems.push(entry);
      if (isCustom) {
        this.emit("response.output_item.added", {
          output_index: idx,
          item: {
            id: entry.id,
            type: "custom_tool_call",
            call_id: entry.call_id,
            name: entry.name,
            ...(entry.namespace ? { namespace: entry.namespace } : {}),
            input: "",
            status: "in_progress",
          },
        });
      } else {
        this.emit("response.output_item.added", {
          output_index: idx,
          item: {
            id: entry.id,
            type: "function_call",
            call_id: entry.call_id,
            name: entry.name,
            ...(entry.namespace ? { namespace: entry.namespace } : {}),
            arguments: "",
            status: "in_progress",
          },
        });
      }
    } else {
      if (callId && (!entry.call_id || /^call_\d+/.test(entry.call_id))) entry.call_id = callId;
      if (name && !entry.wireName) {
        entry.wireName = name;
        const route = this.toolCatalog?.wireToRoute.get(name);
        entry.name = route ? route.name : name;
        entry.namespace = route?.namespace || null;
      }
    }
    if (argsDelta) {
      entry.arguments += argsDelta;
      if (entry.type === "function_call") {
        this.emit("response.function_call_arguments.delta", {
          item_id: entry.id,
          output_index: entry.outputIndex,
          delta: argsDelta,
        });
      }
    }
  }

  /**
   * Ensures a completed tool call has its authoritative call_id and valid JSON arguments
   * (protecting against providers whose streamed deltas are empty, partial, or non-JSON).
   */
  finalizeToolCall({ key, callId, name, serializedArgs }) {
    let entry = this.toolCalls.get(key);
    if (!entry) {
      this.pushToolCallDelta({ key, callId, name, argsDelta: serializedArgs || "{}" });
      return;
    }
    if (callId) entry.call_id = callId;
    if (name && !entry.wireName) {
      entry.wireName = name;
      const route = this.toolCatalog?.wireToRoute.get(name);
      entry.name = route ? route.name : name;
      entry.namespace = route?.namespace || null;
    }
    const candidate = serializedArgs || "{}";
    let currentValid = false;
    if (entry.arguments && entry.arguments.trim()) {
      try {
        JSON.parse(entry.arguments);
        currentValid = true;
      } catch {
        currentValid = false;
      }
    }
    if (!currentValid) {
      const missingDelta = !entry.arguments ? candidate : "";
      entry.arguments = candidate;
      if (missingDelta && entry.type === "function_call") {
        this.emit("response.function_call_arguments.delta", {
          item_id: entry.id,
          output_index: entry.outputIndex,
          delta: missingDelta,
        });
      }
    }
  }

  setUsage(inputTokens, outputTokens) {
    if (typeof inputTokens === "number" && inputTokens >= 0) this.usage.input_tokens = inputTokens;
    if (typeof outputTokens === "number" && outputTokens >= 0) this.usage.output_tokens = outputTokens;
    this.usage.total_tokens = this.usage.input_tokens + this.usage.output_tokens;
  }

  addUsage(inputTokens, outputTokens) {
    if (typeof inputTokens === "number" && inputTokens >= 0) this.usage.input_tokens += inputTokens;
    if (typeof outputTokens === "number" && outputTokens >= 0) this.usage.output_tokens += outputTokens;
    this.usage.total_tokens = this.usage.input_tokens + this.usage.output_tokens;
  }

  fail(message, { code = "upstream_stream_error", type = "upstream_error" } = {}) {
    if (this.finished) return;
    this.start();
    this.emit("response.failed", {
      response: {
        id: this.responseId,
        object: "response",
        status: "failed",
        model: this.model,
        error: {
          code: String(code || "upstream_stream_error"),
          type: String(type || "upstream_error"),
          message: String(message || "Upstream stream interrupted"),
        },
      },
    });
    this.finished = true;
    this.res.end();
  }

  _cacheReasoningForCall(callId) {
    if (!this.reasoningCache || !callId) return;
    const allReasoning = this.outputItems
      .filter((i) => i.type === "reasoning" && i.text)
      .map((i) => i.text)
      .join("\n");
    if (allReasoning || this.signature || this.thoughtSignature) {
      this.reasoningCache.set(callId, {
        text: allReasoning,
        signature: this.signature,
        thoughtSignature: this.thoughtSignature,
      });
    }
  }

  _unwrapCustomInput(rawArgs, toolName = "") {
    let extracted = null;
    try {
      const parsed = JSON.parse(rawArgs || "{}");
      if (typeof parsed === "string") {
        extracted = parsed;
      } else if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
        const preferredKeys = ["input", "code", "script", "patch", "diff", "source", "payload", "content", "text"];
        for (const k of preferredKeys) {
          if (typeof parsed[k] === "string") {
            extracted = parsed[k];
            break;
          }
        }
        if (extracted === null) {
          const stringEntries = Object.entries(parsed).filter(([, v]) => typeof v === "string");
          if (stringEntries.length === 1) {
            extracted = stringEntries[0][1];
          }
        }
      }
    } catch {
      // pass raw text directly
    }
    let text = extracted !== null ? extracted : rawArgs || "";
    if (toolName === "exec" && typeof text === "string") {
      const fenceMatch = text.trim().match(/^```(?:js|javascript|mjs|ts|typescript)?\s*\n([\s\S]*?)\n```$/i);
      if (fenceMatch) text = fenceMatch[1];
    }
    return text;
  }

  finish() {
    if (this.finished) return;
    this.start();
    const finalOutput = [];

    for (const item of this.outputItems) {
      if (item.doneItem) {
        finalOutput.push(item.doneItem);
        continue;
      }
      if (item.type === "reasoning") {
        const encrypted = encodeReasoningEnvelope({
          text: item.text,
          signature: this.signature,
          thoughtSignature: this.thoughtSignature,
        });
        const doneItem = {
          id: item.id,
          type: "reasoning",
          status: "completed",
          summary: item.text ? [{ type: "summary_text", text: item.text }] : [],
          ...(encrypted ? { encrypted_content: encrypted } : {}),
        };
        this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
        finalOutput.push(doneItem);
      } else if (item.type === "message") {
        const part = { type: "output_text", text: item.text, annotations: [] };
        this.emit("response.output_text.done", {
          item_id: item.id,
          output_index: item.outputIndex,
          content_index: 0,
          text: item.text,
        });
        this.emit("response.content_part.done", {
          item_id: item.id,
          output_index: item.outputIndex,
          content_index: 0,
          part,
        });
        const doneItem = {
          id: item.id,
          type: "message",
          role: "assistant",
          status: "completed",
          content: [part],
        };
        this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
        finalOutput.push(doneItem);
      } else if (item.type === "custom_tool_call") {
        this._cacheReasoningForCall(item.call_id);
        const rawInput = this._unwrapCustomInput(item.arguments, item.name);
        if (rawInput.length > 0) {
          this.emit("response.custom_tool_call_input.delta", {
            item_id: item.id,
            call_id: item.call_id,
            output_index: item.outputIndex,
            delta: rawInput,
          });
        }
        this.emit("response.custom_tool_call_input.done", {
          item_id: item.id,
          call_id: item.call_id,
          output_index: item.outputIndex,
          input: rawInput,
        });
        const doneItem = {
          id: item.id,
          type: "custom_tool_call",
          call_id: item.call_id,
          name: item.name,
          ...(item.namespace ? { namespace: item.namespace } : {}),
          input: rawInput,
          status: "completed",
        };
        this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
        finalOutput.push(doneItem);
      } else if (item.type === "function_call") {
        this._cacheReasoningForCall(item.call_id);
        const args = item.arguments || "{}";
        this.emit("response.function_call_arguments.done", {
          item_id: item.id,
          output_index: item.outputIndex,
          arguments: args,
        });
        const doneItem = {
          id: item.id,
          type: "function_call",
          call_id: item.call_id,
          name: item.name,
          ...(item.namespace ? { namespace: item.namespace } : {}),
          arguments: args,
          status: "completed",
        };
        this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
        finalOutput.push(doneItem);
      } else if (item.type === "web_search_call") {
        const doneItem = {
          id: item.id,
          type: "web_search_call",
          status: "completed",
          action: item.action,
        };
        this.emit("response.output_item.done", { output_index: item.outputIndex, item: doneItem });
        finalOutput.push(doneItem);
      }
    }

    this.emit("response.completed", {
      response: {
        id: this.responseId,
        object: "response",
        status: "completed",
        model: this.model,
        output: finalOutput,
        usage: this.usage,
      },
    });
    this.finished = true;
    this.res.end();
  }

  buildFinalResponseObject() {
    const finalOutput = this.outputItems.map((item) => {
      if (item.doneItem) return item.doneItem;
      if (item.type === "reasoning") {
        const encrypted = encodeReasoningEnvelope({
          text: item.text,
          signature: this.signature,
          thoughtSignature: this.thoughtSignature,
        });
        return {
          id: item.id,
          type: "reasoning",
          status: "completed",
          summary: item.text ? [{ type: "summary_text", text: item.text }] : [],
          ...(encrypted ? { encrypted_content: encrypted } : {}),
        };
      }
      if (item.type === "message") {
        return {
          id: item.id,
          type: "message",
          role: "assistant",
          status: "completed",
          content: [{ type: "output_text", text: item.text, annotations: [] }],
        };
      }
      if (item.type === "custom_tool_call") {
        this._cacheReasoningForCall(item.call_id);
        return {
          id: item.id,
          type: "custom_tool_call",
          call_id: item.call_id,
          name: item.name,
          ...(item.namespace ? { namespace: item.namespace } : {}),
          input: this._unwrapCustomInput(item.arguments),
          status: "completed",
        };
      }
      if (item.type === "web_search_call") {
        return {
          id: item.id,
          type: "web_search_call",
          status: "completed",
          action: item.action,
        };
      }
      this._cacheReasoningForCall(item.call_id);
      return {
        id: item.id,
        type: "function_call",
        call_id: item.call_id,
        name: item.name,
        ...(item.namespace ? { namespace: item.namespace } : {}),
        arguments: item.arguments || "{}",
        status: "completed",
      };
    });
    return {
      id: this.responseId,
      object: "response",
      status: "completed",
      model: this.model,
      output: finalOutput,
      usage: this.usage,
    };
  }
}

/**
 * Incrementally parse a `ReadableStream` of UTF-8 SSE frames and invoke `onEvent(eventName, dataStr)`.
 */
export async function consumeSseStream(readableStream, onEvent) {
  const reader = readableStream.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let currentEvent = "";
  let dataLines = [];

  const flush = () => {
    if (dataLines.length > 0) {
      onEvent(currentEvent || "message", dataLines.join("\n"));
    }
    currentEvent = "";
    dataLines = [];
  };

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let nl;
    while ((nl = buffer.indexOf("\n")) >= 0) {
      const line = buffer.slice(0, nl).replace(/\r$/, "");
      buffer = buffer.slice(nl + 1);
      if (line === "") {
        flush();
      } else if (line.startsWith(":")) {
        // SSE comment / keepalive
      } else if (line.startsWith("event:")) {
        currentEvent = line.slice(6).trim();
      } else if (line.startsWith("data:")) {
        dataLines.push(line.slice(5).trimStart());
      }
    }
  }
  if (buffer.trim()) {
    const tail = buffer.replace(/\r$/, "");
    if (tail.startsWith("data:")) dataLines.push(tail.slice(5).trimStart());
  }
  flush();
}
