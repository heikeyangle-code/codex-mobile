/**
 * Pure OpenAI Responses API (`/v1/responses`) <-> multi-provider protocol translator
 * for Codex for Android Channel B.
 *
 * Supports true incremental SSE streaming, multimodal inputs (`input_image`),
 * reasoning / thinking streams, and bidirectional tool calls across:
 *  - OpenAI Chat Completions (`openai-completions` / DeepSeek / OpenRouter / Qwen / One-API)
 *  - Anthropic Messages (`anthropic-messages`)
 *  - Google Gemini GenerateContent (`google-generative-ai`)
 *  - Native Responses pass-through (`openai-responses` / `azure-openai-responses`)
 */

export function parseDataUri(url) {
  if (typeof url !== "string" || !url.startsWith("data:")) return null;
  const comma = url.indexOf(",");
  if (comma < 0) return null;
  const meta = url.slice(5, comma);
  const data = url.slice(comma + 1);
  const mediaType = meta.split(";")[0] || "image/png";
  return { mediaType, data };
}

/**
 * Normalize Responses API `input` (string or item array) + `instructions` into
 * canonical messages with text, images, tool calls, and tool results.
 */
export function normalizeResponsesInput(body) {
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

    if (item.type === "function_call") {
      messages.push({
        role: "assistant_tool_call",
        callId: item.call_id || item.id || `call_${messages.length}`,
        name: item.name || "tool",
        arguments: typeof item.arguments === "string" ? item.arguments : JSON.stringify(item.arguments ?? {}),
      });
      continue;
    }

    if (item.type === "function_call_output") {
      messages.push({
        role: "tool",
        callId: item.call_id || "",
        output: typeof item.output === "string" ? item.output : JSON.stringify(item.output ?? ""),
      });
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
  return messages;
}

export function extractFunctionTools(body) {
  if (!Array.isArray(body.tools)) return [];
  const out = [];
  for (const t of body.tools) {
    if (!t || typeof t !== "object") continue;
    if (t.type === "function") {
      const fn = t.function && typeof t.function === "object" ? t.function : t;
      if (typeof fn.name === "string" && fn.name.trim()) {
        out.push({
          name: fn.name.trim(),
          description: fn.description || "",
          parameters: fn.parameters || { type: "object", properties: {} },
        });
      }
    }
  }
  return out;
}

// ============================================================================
// Upstream Request Builders
// ============================================================================

export function buildOpenAIChatRequest(body, provider = {}) {
  const compat = provider.compat || {};
  const normalized = normalizeResponsesInput(body);
  const messages = [];

  for (const m of normalized) {
    if (m.role === "assistant_tool_call") {
      const tc = {
        id: m.callId,
        type: "function",
        function: { name: m.name, arguments: m.arguments },
      };
      const prev = messages[messages.length - 1];
      if (prev && prev.role === "assistant" && Array.isArray(prev.tool_calls)) {
        prev.tool_calls.push(tc);
      } else {
        messages.push({ role: "assistant", content: null, tool_calls: [tc] });
      }
      continue;
    }
    if (m.role === "tool") {
      messages.push({
        role: "tool",
        tool_call_id: m.callId,
        content: m.output,
      });
      continue;
    }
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
  // Only forward reasoning effort when explicitly supported by the model or compat config.
  // Non-reasoning OpenAI-compatible models (e.g. deepseek-chat / deepseek-flash) reject reasoning_effort with HTTP 400.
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
  const tools = extractFunctionTools(body);
  if (tools.length > 0) {
    req.tools = tools.map((fn) => ({
      type: "function",
      function: { name: fn.name, description: fn.description, parameters: fn.parameters },
    }));
  }
  return req;
}

export function buildAnthropicRequest(body) {
  const normalized = normalizeResponsesInput(body);
  const systemParts = [];
  const messages = [];

  for (const m of normalized) {
    if (m.role === "system") {
      systemParts.push(m.parts.map((p) => p.text).join("\n"));
      continue;
    }
    if (m.role === "assistant_tool_call") {
      let inputObj = {};
      try {
        inputObj = JSON.parse(m.arguments || "{}");
      } catch {
        inputObj = {};
      }
      messages.push({
        role: "assistant",
        content: [{ type: "tool_use", id: m.callId, name: m.name, input: inputObj }],
      });
      continue;
    }
    if (m.role === "tool") {
      messages.push({
        role: "user",
        content: [{ type: "tool_result", tool_use_id: m.callId, content: m.output }],
      });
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
    messages.push({ role: m.role === "assistant" ? "assistant" : "user", content });
  }

  const req = {
    model: body.model,
    max_tokens: body.max_output_tokens || body.max_tokens || 8192,
    stream: body.stream !== false,
    messages,
  };
  if (systemParts.length > 0) req.system = systemParts.join("\n\n");
  if (typeof body.temperature === "number") req.temperature = body.temperature;
  if (body.reasoning?.effort && body.reasoning.effort !== "none") {
    const budgetByEffort = { minimal: 1024, low: 2048, medium: 6144, high: 12288, xhigh: 24576, max: 32768 };
    const budget = budgetByEffort[body.reasoning.effort] || 4096;
    req.thinking = { type: "enabled", budget_tokens: Math.min(budget, Math.max(1024, req.max_tokens - 1024)) };
  }
  const tools = extractFunctionTools(body);
  if (tools.length > 0) {
    req.tools = tools.map((fn) => ({
      name: fn.name,
      description: fn.description,
      input_schema: fn.parameters,
    }));
  }
  return req;
}

export function buildGeminiRequest(body) {
  const normalized = normalizeResponsesInput(body);
  const systemParts = [];
  const contents = [];

  for (const m of normalized) {
    if (m.role === "system") {
      systemParts.push(m.parts.map((p) => p.text).join("\n"));
      continue;
    }
    if (m.role === "assistant_tool_call") {
      let args = {};
      try {
        args = JSON.parse(m.arguments || "{}");
      } catch {
        args = {};
      }
      contents.push({ role: "model", parts: [{ functionCall: { name: m.name, args } }] });
      continue;
    }
    if (m.role === "tool") {
      contents.push({
        role: "user",
        parts: [{ functionResponse: { name: m.callId || "tool", response: { result: m.output } } }],
      });
      continue;
    }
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
    contents.push({ role: m.role === "assistant" ? "model" : "user", parts });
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

  const tools = extractFunctionTools(body);
  if (tools.length > 0) {
    req.tools = [
      {
        functionDeclarations: tools.map((fn) => ({
          name: fn.name,
          description: fn.description,
          parameters: fn.parameters,
        })),
      },
    ];
  }
  return req;
}

// ============================================================================
// Incremental Responses API SSE Emitter
// ============================================================================

export class ResponsesSseEmitter {
  constructor(res, { responseId, model }) {
    this.res = res;
    this.responseId = responseId;
    this.model = model;
    this.seq = 0;
    this.outputItems = [];
    this.messageItem = null;
    this.reasoningItem = null;
    this.toolCalls = new Map();
    this.usage = { input_tokens: 0, output_tokens: 0, total_tokens: 0 };
    this.started = false;
    this.finished = false;
  }

  emit(eventType, payload) {
    if (this.finished) return;
    const framed = { type: eventType, sequence_number: this.seq++, ...payload };
    this.res.write(`event: ${eventType}\ndata: ${JSON.stringify(framed)}\n\n`);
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
      entry = {
        id: `fc_${this.responseId}_${idx}`,
        type: "function_call",
        call_id: callId || `call_${idx}`,
        name: name || "",
        arguments: "",
        status: "in_progress",
        outputIndex: idx,
      };
      this.toolCalls.set(key, entry);
      this.outputItems.push(entry);
      this.emit("response.output_item.added", {
        output_index: idx,
        item: {
          id: entry.id,
          type: "function_call",
          call_id: entry.call_id,
          name: entry.name,
          arguments: "",
          status: "in_progress",
        },
      });
    } else {
      if (callId && !entry.call_id) entry.call_id = callId;
      if (name && !entry.name) entry.name = name;
    }
    if (argsDelta) {
      entry.arguments += argsDelta;
      this.emit("response.function_call_arguments.delta", {
        item_id: entry.id,
        output_index: entry.outputIndex,
        delta: argsDelta,
      });
    }
  }

  setUsage(inputTokens, outputTokens) {
    if (typeof inputTokens === "number" && inputTokens >= 0) this.usage.input_tokens = inputTokens;
    if (typeof outputTokens === "number" && outputTokens >= 0) this.usage.output_tokens = outputTokens;
    this.usage.total_tokens = this.usage.input_tokens + this.usage.output_tokens;
  }

  finish() {
    if (this.finished) return;
    this.start();
    const finalOutput = [];

    for (const item of this.outputItems) {
      if (item.type === "reasoning") {
        const doneItem = {
          id: item.id,
          type: "reasoning",
          status: "completed",
          summary: item.text ? [{ type: "summary_text", text: item.text }] : [],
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
      } else if (item.type === "function_call") {
        this.emit("response.function_call_arguments.done", {
          item_id: item.id,
          output_index: item.outputIndex,
          arguments: item.arguments,
        });
        const doneItem = {
          id: item.id,
          type: "function_call",
          call_id: item.call_id,
          name: item.name,
          arguments: item.arguments,
          status: "completed",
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
      if (item.type === "reasoning") {
        return {
          id: item.id,
          type: "reasoning",
          status: "completed",
          summary: item.text ? [{ type: "summary_text", text: item.text }] : [],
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
      return {
        id: item.id,
        type: "function_call",
        call_id: item.call_id,
        name: item.name,
        arguments: item.arguments,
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
