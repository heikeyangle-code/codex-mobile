/**
 * Upstream Error Classifier & Codex-Native Zero-Retry Mapper
 * for Codex for Android Channel B (Pi-AI Responses Gateway).
 *
 * Maps upstream third-party provider errors into exact Codex `codex-api` /
 * `codex-protocol` terminal vs. retryable semantics so non-retryable failures
 * (402 Insufficient Balance / 欠费, 401/403 Auth & Region Denials, 404 Model
 * Not Found, 400/422 Invalid Request, Content Policy, Context Window Exceeded)
 * fail FAST with 0 retries and surface the exact upstream reason verbatim.
 *
 * Upstream `openai/codex` (`rust-v0.177.4`) contract:
 *  - HTTP Transport retries ONLY 429 and 5xx (NEVER 400, 403, 404).
 *  - Stream/Response layer (`CodexErr::retry_policy`) has `RetryPolicy::Never` for:
 *      - `inference_hook_denied` (HTTP 403 or SSE `response.failed`) -> displays `{message}` verbatim
 *      - `model_not_found`       (HTTP 404 or SSE `response.failed`) -> displays `{message}` verbatim
 *      - `invalid_prompt`        (HTTP 400 or SSE `response.failed`) -> displays `{message}` verbatim
 *      - `content_policy_violation` (HTTP 400 or SSE `response.failed`) -> displays `{message}` verbatim
 *      - `context_length_exceeded`  (HTTP 400 or SSE `response.failed`) -> triggers Codex auto-compaction
 */

const BILLING_RE =
  /(?:insufficient[_\s-]?balance|insufficient[_\s-]?quota|insufficient[_\s-]?funds|insufficient[_\s-]?credit|credit[_\s-]?balance[_\s-]?exhausted|payment[_\s-]?required|billing[_\s-]?(?:hard[_\s-]?limit|limit|error|not[_\s-]?active|inactive)|out[_\s-]?of[_\s-]?credits?|no[_\s-]?credits?|exceeded[_\s-]?(?:your[_\s-]?)?(?:current[_\s-]?)?(?:quota|spend[_\s-]?limit|monthly[_\s-]?limit|usage[_\s-]?limit)|spend[_\s-]?limit|account[_\s-]?(?:suspended|overdue|delinquent|frozen|arrears)|余额不足|欠费|额度不足|配额不足|费用不足|账户欠费|充值|已用完)/i;

const AUTH_OR_REGION_RE =
  /(?:invalid[_\s-]?api[_\s-]?key|incorrect[_\s-]?api[_\s-]?key|api[_\s-]?key[_\s-]?(?:invalid|expired|revoked|missing|not[_\s-]?found)|unauthorized|authentication[_\s-]?failed|invalid[_\s-]?token|token[_\s-]?expired|access[_\s-]?denied|permission[_\s-]?denied|forbidden|illegal[_\s-]?api[_\s-]?invocation|unsupported[_\s-]?(?:country|region|territory|location)|region[_\s-]?(?:not[_\s-]?supported|blocked|restricted)|geo[_\s-]?blocked|ip[_\s-]?(?:blocked|not[_\s-]?allowed|whitelist)|invalid[_\s-]?authorization|apikey[_\s-]?invalid|鉴权失败|认证失败|无权访问|地区不支持|非法调用)/i;

const CONTEXT_LENGTH_RE =
  /(?:context[_\s-]?length[_\s-]?exceeded|maximum[_\s-]?context[_\s-]?length|context[_\s-]?window[_\s-]?exceeded|prompt[_\s-]?is[_\s-]?too[_\s-]?long|input[_\s-]?is[_\s-]?too[_\s-]?long|too[_\s-]?many[_\s-]?tokens|exceeds[_\s-]?(?:the[_\s-]?)?(?:model'?s?[_\s-]?)?(?:max(?:imum)?[_\s-]?)?(?:context|token|input)[_\s-]?(?:length|limit|window)|request[_\s-]?too[_\s-]?large|tokens?[_\s-]?exceed|上下文过长|超出上下文|超出最大长度)/i;

const MODEL_NOT_FOUND_RE =
  /(?:model[_\s-]?not[_\s-]?found|model\s+[`'"]?[^\s`'"]+[`'"]?\s+(?:does\s+not\s+exist|not\s+found|is\s+not\s+(?:available|supported|found))|no[_\s-]?such[_\s-]?model|unknown[_\s-]?model|invalid[_\s-]?model|unsupported[_\s-]?model|模型不存在|不支持该模型)/i;

const CONTENT_POLICY_RE =
  /(?:content[_\s-]?policy[_\s-]?violation|content[_\s-]?filter|content[_\s-]?management[_\s-]?policy|safety[_\s-]?(?:system|policy|filter|block)|moderation[_\s-]?block|violat(?:es|ed)[_\s-]?(?:our[_\s-]?)?(?:usage|content|safety)[_\s-]?polic|output[_\s-]?blocked|input[_\s-]?blocked|敏感内容|内容安全|审核未通过)/i;

const INVALID_REQUEST_RE =
  /(?:messages\s+with\s+role\s+['"]?tool['"]?|tool_call_id|tool_calls|invalid[_\s-]?request|invalid[_\s-]?parameter|invalid[_\s-]?argument|invalid[_\s-]?schema|missing[_\s-]?required|malformed|unprocessable|validation[_\s-]?error|bad[_\s-]?request|unsupported[_\s-]?(?:parameter|value|media|format|role)|schema[_\s-]?error)/i;

const RATE_LIMIT_RE =
  /(?:rate[_\s-]?limit|too[_\s-]?many[_\s-]?requests|requests[_\s-]?per[_\s-]?min|tokens[_\s-]?per[_\s-]?min|rpm[_\s-]?limit|tpm[_\s-]?limit|qps[_\s-]?limit|throttl(?:ed|ing)|slow[_\s-]?down|并发超限|请求过于频繁|限流)/i;

const TRANSIENT_RE =
  /(?:overloaded|server[_\s-]?is[_\s-]?overloaded|service[_\s-]?unavailable|temporarily[_\s-]?unavailable|bad[_\s-]?gateway|gateway[_\s-]?timeout|internal[_\s-]?server[_\s-]?error|upstream[_\s-]?(?:timeout|unavailable|connect|reset)|econnreset|econnrefused|etimedout|epipe|enotfound|ehostunreach|socket[_\s-]?hang[_\s-]?up|terminated|fetch[_\s-]?failed|network[_\s-]?error|connection[_\s-]?(?:reset|closed|refused|timed[_\s-]?out)|stream[_\s-]?ended[_\s-]?without|aborted)/i;

const NUMERIC_AUTH_CODES = new Set([11128, 10001, 10002, 10003, 10004, 20003, 30001]);
const NUMERIC_BILLING_CODES = new Set([402, 10008, 10011, 10012, 1113, 30002, 30003, 30005]);

/**
 * Unwraps nested / double-encoded JSON error strings commonly returned by third-party
 * LLM relays (e.g. `502: {"message":"{\"code\":11128,\"msg\":\"Illegal API invocation...\"}"}`).
 */
export function unwrapUpstreamError(rawInput, explicitStatus = null) {
  let status = typeof explicitStatus === "number" && explicitStatus >= 100 && explicitStatus <= 599
    ? explicitStatus
    : null;
  let code = null;
  let numericCode = null;
  let type = null;
  let message = "";

  const inspectObject = (obj, depth = 0) => {
    if (!obj || typeof obj !== "object" || depth > 5) return;
    if (status === null) {
      const s = Number(obj.status ?? obj.statusCode ?? obj.httpStatus ?? obj.http_status);
      if (Number.isInteger(s) && s >= 100 && s <= 599) status = s;
    }
    if (obj.error && typeof obj.error === "object") {
      inspectObject(obj.error, depth + 1);
    }
    if (obj.metadata?.raw && typeof obj.metadata.raw === "string") {
      inspectString(obj.metadata.raw, depth + 1);
    }
    if (!type && typeof obj.type === "string" && obj.type.trim()) {
      type = obj.type.trim();
    }
    if (obj.code !== undefined && obj.code !== null) {
      if (typeof obj.code === "number") {
        if (numericCode === null) numericCode = obj.code;
        if (!code) code = String(obj.code);
      } else if (typeof obj.code === "string" && obj.code.trim()) {
        if (!code) code = obj.code.trim();
        const asNum = Number(obj.code);
        if (Number.isInteger(asNum) && numericCode === null) numericCode = asNum;
      }
    }
    const candidate =
      (typeof obj.msg === "string" && obj.msg.trim() ? obj.msg.trim() : "") ||
      (typeof obj.message === "string" && obj.message.trim() ? obj.message.trim() : "") ||
      (typeof obj.detail === "string" && obj.detail.trim() ? obj.detail.trim() : "") ||
      (typeof obj.error === "string" && obj.error.trim() ? obj.error.trim() : "");
    if (candidate) {
      inspectString(candidate, depth + 1);
    }
  };

  const inspectString = (str, depth = 0) => {
    const trimmed = String(str || "").trim();
    if (!trimmed || depth > 5) return;

    // Strip leading HTTP status prefixes like `402: {...}`, `HTTP 400: ...`, `Error: 401 ...`
    const prefixMatch = /^(?:(?:Error|APIError|Upstream|HTTP)\s*:?\s*)*(\d{3})\s*(?:[A-Za-z ]{0,24})?:\s*([\s\S]+)$/i.exec(trimmed);
    if (prefixMatch) {
      const parsedStatus = Number(prefixMatch[1]);
      if (parsedStatus >= 400 && parsedStatus <= 599 && (status === null || status === 502)) {
        status = parsedStatus;
      }
      inspectString(prefixMatch[2], depth + 1);
      return;
    }

    // Try parsing JSON body (including JSON embedded inside a message)
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      try {
        const parsed = JSON.parse(trimmed);
        if (Array.isArray(parsed)) {
          if (parsed[0]) inspectObject(parsed[0], depth + 1);
        } else {
          inspectObject(parsed, depth + 1);
        }
        if (message) return;
      } catch {
        // Fall through to plain text / embedded JSON extraction
      }
    }

    const braceStart = trimmed.indexOf("{");
    const braceEnd = trimmed.lastIndexOf("}");
    if (braceStart > 0 && braceEnd > braceStart) {
      const before = trimmed.slice(0, braceStart);
      const stMatch = /\b([45]\d{2})\b/.exec(before);
      if (stMatch && (status === null || status === 502)) {
        status = Number(stMatch[1]);
      }
      try {
        const parsed = JSON.parse(trimmed.slice(braceStart, braceEnd + 1));
        inspectObject(parsed, depth + 1);
        if (message) return;
      } catch {
        // Keep raw trimmed string below
      }
    }

    if (!message || trimmed.length < message.length) {
      message = trimmed;
    }
  };

  if (rawInput instanceof Error) {
    inspectObject(rawInput, 0);
    if (rawInput.cause) inspectObject(rawInput.cause, 1);
    inspectString(rawInput.message, 0);
  } else if (rawInput && typeof rawInput === "object") {
    inspectObject(rawInput, 0);
  } else {
    inspectString(String(rawInput ?? ""), 0);
  }

  const finalMessage = (message || String(rawInput?.message || rawInput || "Upstream request failed"))
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, 700);

  return {
    upstreamStatus: status,
    upstreamCode: code,
    numericCode,
    upstreamType: type,
    message: finalMessage,
  };
}

/**
 * Classifies any upstream provider error into exact retryability, HTTP response status,
 * and Codex-native `error.code` so `codex-cli` handles it optimally with zero wasted retries.
 */
export function classifyUpstreamError(rawInput, { status = null, headers = null, activeProxy = "" } = {}) {
  const parsed = unwrapUpstreamError(rawInput, status);
  const st = parsed.upstreamStatus;
  const combined = `${parsed.upstreamCode || ""} ${parsed.upstreamType || ""} ${parsed.message}`;

  // Detect broken system proxy refusal first
  if (activeProxy && /ECONNREFUSED|ENOTFOUND|EHOSTUNREACH/i.test(parsed.message)) {
    const proxyMsg = `System proxy (${activeProxy}) refused connection: ${parsed.message}. Please turn on your proxy app or clear the system/Wi-Fi proxy.`;
    return {
      category: "proxy_error",
      retryable: false,
      httpStatus: 403,
      codexCode: "inference_hook_denied",
      errorType: "proxy_error",
      upstreamStatus: st,
      retryAfterMs: null,
      message: proxyMsg,
    };
  }

  const prefixStatus = st ? `[HTTP ${st}] ` : "";
  const decoratedMsg = parsed.message.startsWith("[HTTP ") ? parsed.message : `${prefixStatus}${parsed.message}`;

  // 1. Billing / Insufficient Balance / Quota / Spend Limit (NEVER retry!)
  if (
    st === 402 ||
    NUMERIC_BILLING_CODES.has(parsed.numericCode) ||
    BILLING_RE.test(combined)
  ) {
    return {
      category: "billing",
      retryable: false,
      httpStatus: 403,
      codexCode: "inference_hook_denied",
      errorType: "insufficient_balance",
      upstreamStatus: st || 402,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 2. Context window / token length exceeded (triggers Codex auto-compaction, 0 retries!)
  if (CONTEXT_LENGTH_RE.test(combined)) {
    return {
      category: "context_length",
      retryable: false,
      httpStatus: 400,
      codexCode: "context_length_exceeded",
      errorType: "invalid_request_error",
      upstreamStatus: st || 400,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 3. Model not found (0 retries, verbatim message)
  if (st === 404 || MODEL_NOT_FOUND_RE.test(combined)) {
    return {
      category: "model_not_found",
      retryable: false,
      httpStatus: 404,
      codexCode: "model_not_found",
      errorType: "invalid_request_error",
      upstreamStatus: st || 404,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 4. Content policy / moderation block (0 retries, verbatim message)
  if (CONTENT_POLICY_RE.test(combined)) {
    return {
      category: "content_policy",
      retryable: false,
      httpStatus: 400,
      codexCode: "content_policy_violation",
      errorType: "content_policy_violation",
      upstreamStatus: st || 400,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 5. Auth / Permission / Region block / Illegal API invocation — even if wrapped in 502! (0 retries!)
  if (
    st === 401 ||
    st === 403 ||
    NUMERIC_AUTH_CODES.has(parsed.numericCode) ||
    AUTH_OR_REGION_RE.test(combined)
  ) {
    return {
      category: "auth",
      retryable: false,
      httpStatus: 403,
      codexCode: "inference_hook_denied",
      errorType: "authentication_error",
      upstreamStatus: st || 403,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 6. Client-side 4xx invalid request (400, 405, 413, 415, 422) — NEVER retry!
  if (
    (st !== null && st >= 400 && st < 500 && st !== 408 && st !== 409 && st !== 429) ||
    INVALID_REQUEST_RE.test(combined)
  ) {
    return {
      category: "invalid_request",
      retryable: false,
      httpStatus: 400,
      codexCode: "invalid_prompt",
      errorType: "invalid_request_error",
      upstreamStatus: st || 400,
      retryAfterMs: null,
      message: decoratedMsg,
    };
  }

  // 7. True rate-limit (429 NOT billing)
  const retryAfterMs = parseRetryAfterMs(headers);
  if (st === 429 || RATE_LIMIT_RE.test(combined)) {
    return {
      category: "rate_limit",
      retryable: true,
      httpStatus: 429,
      codexCode: "rate_limit_exceeded",
      errorType: "rate_limit_error",
      upstreamStatus: st || 429,
      retryAfterMs,
      message: decoratedMsg,
    };
  }

  // 8. True transient server/network failure (408, 409, 500, 502, 503, 504, 529, socket drop)
  if (
    st === 408 ||
    st === 409 ||
    (st !== null && st >= 500) ||
    TRANSIENT_RE.test(combined)
  ) {
    return {
      category: "transient",
      retryable: true,
      httpStatus: st && st >= 500 && st <= 599 ? st : 503,
      codexCode: "server_is_overloaded",
      errorType: "upstream_transient_error",
      upstreamStatus: st || 503,
      retryAfterMs,
      message: decoratedMsg,
    };
  }

  // Default fallback: treat unknown provider rejection as non-retryable invalid_prompt so
  // mysterious third-party errors don't silently hang in 5x retry loops.
  return {
    category: "upstream_error",
    retryable: false,
    httpStatus: 400,
    codexCode: "invalid_prompt",
    errorType: "upstream_error",
    upstreamStatus: st,
    retryAfterMs: null,
    message: decoratedMsg,
  };
}

function parseRetryAfterMs(headers) {
  if (!headers) return null;
  const getHeader = (name) => {
    if (typeof headers.get === "function") return headers.get(name);
    const lower = name.toLowerCase();
    for (const [k, v] of Object.entries(headers)) {
      if (k.toLowerCase() === lower) return Array.isArray(v) ? v[0] : v;
    }
    return null;
  };
  const msVal = getHeader("retry-after-ms");
  if (msVal) {
    const parsed = Number.parseFloat(String(msVal));
    if (Number.isFinite(parsed) && parsed > 0) return Math.min(parsed, 15_000);
  }
  const secVal = getHeader("retry-after");
  if (secVal) {
    const asNum = Number.parseFloat(String(secVal));
    if (Number.isFinite(asNum) && asNum > 0) return Math.min(asNum * 1000, 15_000);
    const asDate = Date.parse(String(secVal));
    if (Number.isFinite(asDate) && asDate > Date.now()) {
      return Math.min(asDate - Date.now(), 15_000);
    }
  }
  return null;
}

/**
 * Formats a classified error into the standard OpenAI / Codex JSON error payload.
 */
export function buildCodexErrorPayload(classified) {
  return {
    error: {
      code: classified.codexCode,
      type: classified.errorType,
      message: classified.message,
      ...(classified.upstreamStatus ? { upstream_status: classified.upstreamStatus } : {}),
    },
  };
}
