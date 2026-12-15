/**
 * Official `@earendil-works/pi-ai@1.10.0` Runtime Manager for Codex for Android Channel B.
 *
 * Provides 100% parity with `pi-android`'s model & provider system:
 *  - All 44 official built-in Pi-AI providers & 1,689+ models (plus `google-ai-ultra`)
 *  - Persistent `auth.json` (0600, atomic rename) implementing Pi-AI's `CredentialStore`
 *    for ALL built-in OAuth subscriptions, web logins, API keys, and ambient auth
 *  - Transactional JSONC `models.json` (with auto-migration from legacy `providers.json`),
 *    supporting both built-in overrides (`baseUrl`, `apiKey`, `headers`, `compat`,
 *    `modelOverrides`, extra `models[]`) and custom providers (`$ENV_VAR`, `!cmd`, `authHeader`)
 *  - `prefs.json` for `scopedModels`, `modelThinkingLevels`, and `cacheRetention`
 *  - Live endpoint probing (`/models`) and 4-tier Pi-AI built-in catalog enrichment
 *  - Real `models.streamSimple(...)` execution bridge to Codex's `/v1/responses` SSE wire format
 *    with full Codex tool parity (`function`, `custom`/`apply_patch`, `namespace`, `web_search`).
 */

import { execSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { chmodSync, existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import * as piAi from "./pi-ai.bundle.mjs";
import { classifyUpstreamError } from "./error-classifier.mjs";
import {
  GATEWAY_WEB_OPEN_TOOL,
  GATEWAY_WEB_SEARCH_TOOL,
  buildToolCatalog,
  normalizeResponsesInput,
  parseDataUri,
} from "./translator.mjs";

const THINKING_ORDER = ["off", "minimal", "low", "medium", "high", "xhigh", "max"];
const PROBE_TIMEOUT_MS = 12_000;
const PROBE_MAX_BODY_BYTES = 8 * 1024 * 1024;
const CMD_TIMEOUT_MS = 10_000;
const ENV_NAME_RE = /^[A-Za-z_][A-Za-z0-9_]*$/;
const DOLLAR_ENV_RE = /^\$([A-Za-z_][A-Za-z0-9_]*)$/;

const API_STREAM_MAP = {
  "anthropic-messages": piAi.anthropicMessagesApi,
  "azure-openai-responses": piAi.azureOpenAIResponsesApi,
  "bedrock-converse-stream": piAi.bedrockConverseStreamApi,
  "google-generative-ai": piAi.googleGenerativeAIApi,
  "google-interactions": piAi.googleInteractionsApi,
  "google-vertex": piAi.googleVertexApi,
  "mistral-conversations": piAi.mistralConversationsApi,
  "openai-codex-responses": piAi.openAICodexResponsesApi,
  "openai-completions": piAi.openAICompletionsApi,
  "openai-responses": piAi.openAIResponsesApi,
  "pi-messages": piAi.piMessagesApi,
};

// ============================================================================
// JSONC & Atomic File Helpers
// ============================================================================

export function stripJsonComments(text) {
  if (typeof text !== "string" || (!text.includes("//") && !text.includes("/*"))) {
    return typeof text === "string" ? text : "";
  }
  let out = "";
  let inString = false;
  let escaped = false;
  let i = 0;
  const len = text.length;
  while (i < len) {
    const ch = text[i];
    if (inString) {
      out += ch;
      if (escaped) escaped = false;
      else if (ch === "\\") escaped = true;
      else if (ch === '"') inString = false;
      i++;
      continue;
    }
    if (ch === '"') {
      inString = true;
      out += ch;
      i++;
      continue;
    }
    if (ch === "/" && i + 1 < len && text[i + 1] === "/") {
      i += 2;
      while (i < len && text[i] !== "\n") i++;
      continue;
    }
    if (ch === "/" && i + 1 < len && text[i + 1] === "*") {
      i += 2;
      while (i + 1 < len && !(text[i] === "*" && text[i + 1] === "/")) {
        if (text[i] === "\n") out += "\n";
        i++;
      }
      i = i + 1 < len ? i + 2 : len;
      continue;
    }
    out += ch;
    i++;
  }
  return out;
}

function writeFileAtomically(filePath, content, mode = null) {
  mkdirSync(dirname(filePath), { recursive: true });
  const tmp = `${filePath}.${process.pid}.${Date.now()}.tmp`;
  writeFileSync(tmp, content, "utf8");
  if (mode !== null) {
    try {
      chmodSync(tmp, mode);
    } catch {
      // non-POSIX filesystem fallback
    }
  }
  renameSync(tmp, filePath);
  if (mode !== null) {
    try {
      chmodSync(filePath, mode);
    } catch {
      // ignore
    }
  }
}

function resolveSecretValue(raw, cmdCache = null) {
  if (typeof raw !== "string") return undefined;
  const trimmed = raw.trim();
  if (!trimmed) return undefined;
  if (trimmed.startsWith("!")) {
    const cmd = trimmed.slice(1).trim();
    if (!cmd) return undefined;
    if (cmdCache && cmdCache.has(cmd)) return cmdCache.get(cmd);
    try {
      const out = execSync(cmd, {
        encoding: "utf8",
        timeout: CMD_TIMEOUT_MS,
        stdio: ["ignore", "pipe", "ignore"],
      }).trim();
      const val = out || undefined;
      if (cmdCache) cmdCache.set(cmd, val);
      return val;
    } catch {
      if (cmdCache) cmdCache.set(cmd, undefined);
      return undefined;
    }
  }
  const dollar = DOLLAR_ENV_RE.exec(trimmed);
  if (dollar) {
    const val = process.env[dollar[1]];
    return typeof val === "string" && val.trim() ? val.trim() : undefined;
  }
  if (ENV_NAME_RE.test(trimmed) && typeof process.env[trimmed] === "string" && process.env[trimmed].trim()) {
    return process.env[trimmed].trim();
  }
  return trimmed;
}

function resolveHeaderMap(headers, cmdCache = null) {
  if (!headers || typeof headers !== "object") return undefined;
  const out = {};
  for (const [k, v] of Object.entries(headers)) {
    if (!k || v === undefined || v === null) continue;
    const resolved = resolveSecretValue(String(v), cmdCache);
    if (resolved !== undefined) out[k] = resolved;
  }
  return Object.keys(out).length > 0 ? out : undefined;
}

export function supportedThinkingLevelsOf(model) {
  if (!model || !model.reasoning) return [];
  if (typeof piAi.getSupportedThinkingLevels === "function") {
    try {
      const levels = piAi.getSupportedThinkingLevels(model);
      if (Array.isArray(levels)) return levels;
    } catch {
      // fall back below
    }
  }
  const map = model.thinkingLevelMap;
  return THINKING_ORDER.filter((level) => {
    const mapped = map && typeof map === "object" ? map[level] : undefined;
    if (mapped === null) return false;
    if (level === "xhigh" || level === "max") return mapped !== undefined;
    return true;
  });
}

// ============================================================================
// Persistent CredentialStore (`auth.json`, mode 0600, serialized writes)
// ============================================================================

export class FileCredentialStore {
  constructor(filePath) {
    this.filePath = filePath;
    this._chains = new Map();
  }

  _readAllSync() {
    if (!this.filePath || !existsSync(this.filePath)) return {};
    try {
      const raw = readFileSync(this.filePath, "utf8");
      const parsed = JSON.parse(raw);
      return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {};
    } catch {
      return {};
    }
  }

  _writeAllSync(data) {
    if (!this.filePath) return;
    writeFileAtomically(this.filePath, JSON.stringify(data, null, 2) + "\n", 0o600);
  }

  _enqueue(providerId, task) {
    const prev = this._chains.get(providerId) || Promise.resolve();
    const next = prev.then(task, task);
    this._chains.set(providerId, next.catch(() => {}));
    return next;
  }

  async read(providerId) {
    const all = this._readAllSync();
    return all[providerId];
  }

  async list() {
    const all = this._readAllSync();
    return Object.entries(all).map(([providerId, cred]) => ({
      providerId,
      type: cred?.type === "oauth" ? "oauth" : "api_key",
      expires: typeof cred?.expires === "number" ? cred.expires : undefined,
    }));
  }

  async modify(providerId, fn) {
    return this._enqueue(providerId, async () => {
      const all = this._readAllSync();
      const current = all[providerId];
      const updated = await fn(current);
      if (updated === undefined) return current;
      all[providerId] = updated;
      this._writeAllSync(all);
      return updated;
    });
  }

  async delete(providerId) {
    return this._enqueue(providerId, async () => {
      const all = this._readAllSync();
      if (providerId in all) {
        delete all[providerId];
        this._writeAllSync(all);
      }
    });
  }
}

// ============================================================================
// Built-in Catalog Lookup (canonical direct-provider priority, zero prefix leak)
// ============================================================================

const DIRECT_PROVIDERS = new Set([
  "openai",
  "anthropic",
  "google",
  "google-gemini-cli",
  "google-antigravity",
  "google-ai-ultra",
  "deepseek",
  "xai",
  "mistral",
  "groq",
  "cerebras",
  "minimax",
  "minimax-cn",
  "zai",
  "kimi-coding",
  "moonshot",
  "qwen",
  "dashscope",
  "alibaba",
]);

const AGGREGATOR_PROVIDERS = new Set([
  "openrouter",
  "vercel-ai-gateway",
  "opencode",
  "opencode-go",
  "github-copilot",
  "huggingface",
  "amazon-bedrock",
  "google-vertex",
  "azure-openai-responses",
  "zenmux",
  "kilo",
  "kilocode",
  "ai-gateway",
  "litellm",
]);

const VENDOR_COLON_PREFIX_RE = /^(?:openai|anthropic|google|deepseek|qwen|alibaba|meta|meta-llama|mistral|mistralai|x-ai|xai|cohere|perplexity|moonshot|moonshotai|z-ai|zai|zhipu|minimax|bytedance|baidu|tencent|microsoft|nvidia|amazon|amazon-bedrock|nous|nousresearch|liquid|ai21|inflection|stepfun|xiaomi|allenai|arcee|arcee-ai|ibm|inception|meituan|morph|prime-intellect|reka|relace|sao10k|thedrummer|tng|upstage|writer|aion|alfredpros|anthracite|cognitivecomputations|eleutherai|essentialai|gryphe|kwaipilot|mancer|neversleep|openrouter|raifle|scb10x|shisa|switchpoint|undi95)(?:\s+[a-z0-9.+-]+){0,2}:\s+(.+)$/i;

function cleanCatalogDisplayName(rawName, fallbackId = "") {
  const s = String(rawName || "").trim();
  if (!s) return String(fallbackId || "").trim();
  const match = VENDOR_COLON_PREFIX_RE.exec(s);
  if (match && match[1] && match[1].trim().length > 0) {
    return match[1].trim();
  }
  return s;
}

function catalogCandidateRank(m) {
  const prov = String(m?.provider || "").toLowerCase();
  let score = 20;
  if (DIRECT_PROVIDERS.has(prov)) score = 40;
  else if (AGGREGATOR_PROVIDERS.has(prov)) score = 10;
  if (m?.id && !String(m.id).includes("/")) score += 4;
  if (m?.name && !VENDOR_COLON_PREFIX_RE.test(String(m.name))) score += 2;
  if (m?.thinkingLevelMap) score += 1;
  return score;
}

function stripModelPrefixAndTags(raw) {
  let s = String(raw || "").trim().toLowerCase();
  if (!s) return "";
  if (s.startsWith("models/")) s = s.slice(7);
  const slash = s.lastIndexOf("/");
  if (slash >= 0 && slash + 1 < s.length) s = s.slice(slash + 1);
  // Strip routing colon prefixes (e.g. openrouter:deepseek-chat) and Bedrock region/vendor dot prefixes
  s = s.replace(/^(?:openrouter|openai|anthropic|google|deepseek|qwen|mistral|xai|meta|bedrock|vertex|azure):/i, "");
  s = s.replace(/^(?:us|eu|ap|au|jp|global)\./i, "");
  s = s.replace(/^(?:anthropic|meta|amazon|mistral|deepseek|cohere|ai21|stability|twelvelabs)\./i, "");
  // Strip routing/tier suffix tags
  s = s.replace(/:(free|beta|extended|thinking|nitro|exacto|floor|online)$/i, "");
  s = s.replace(/@(?:latest|default)$/i, "");
  return s.trim();
}

function normalizeModelIdForMatch(raw) {
  let s = stripModelPrefixAndTags(raw);
  if (!s) return "";
  // Strip Bedrock version suffix (-v1:0, -v2:0) and date stamps (-20250514, -2025-05-14)
  s = s.replace(/-v\d+(?::\d+)?$/i, "");
  s = s.replace(/-20\d{6}$/, "").replace(/-20\d{2}-\d{2}-\d{2}$/, "");
  // Unify dot/dash version numbers (3.5 <-> 3-5, 4.5 <-> 4-5, 2.5 <-> 2-5)
  s = s.replace(/(\d+)\.(\d+)/g, "$1-$2");
  s = s.replace(/_/g, "-").replace(/-{2,}/g, "-");
  return s.trim();
}

function buildBuiltinIndex(allBuiltinModels) {
  const byProviderAndId = new Map();
  const byProviderAndStripped = new Map();
  const byProviderAndNorm = new Map();
  const byExactId = new Map();
  const byStrippedId = new Map();
  const byNormalizedId = new Map();

  const putBest = (map, key, candidate) => {
    if (!key) return;
    const prev = map.get(key);
    if (!prev || catalogCandidateRank(candidate) > catalogCandidateRank(prev)) {
      map.set(key, candidate);
    }
  };

  for (const m of allBuiltinModels) {
    const prov = String(m.provider || "").toLowerCase();
    const idLower = String(m.id || "").toLowerCase();
    const stripped = stripModelPrefixAndTags(m.id);
    const norm = normalizeModelIdForMatch(m.id);

    if (prov && idLower) {
      byProviderAndId.set(`${prov}::${idLower}`, m);
      if (stripped) putBest(byProviderAndStripped, `${prov}::${stripped}`, m);
      if (norm) putBest(byProviderAndNorm, `${prov}::${norm}`, m);
    }
    putBest(byExactId, idLower, m);
    putBest(byStrippedId, stripped, m);
    putBest(byNormalizedId, norm, m);
  }

  return {
    match(providerId, rawModelId) {
      const id = String(rawModelId || "").trim();
      if (!id) return null;
      const prov = String(providerId || "").trim().toLowerCase();
      const idLower = id.toLowerCase();
      const stripped = stripModelPrefixAndTags(id);
      const norm = normalizeModelIdForMatch(id);

      // Tier 1: Exact (provider, id)
      if (prov) {
        const hit1 = byProviderAndId.get(`${prov}::${idLower}`);
        if (hit1) return hit1;
      }
      // Tier 2: Exact id across all providers (canonical direct-provider priority)
      const hit2 = byExactId.get(idLower);
      if (hit2) return hit2;
      // Tier 3: Prefix/tag-stripped exact match (same provider first, then canonical global)
      if (stripped) {
        if (prov) {
          const hit3p = byProviderAndStripped.get(`${prov}::${stripped}`);
          if (hit3p) return hit3p;
        }
        const hit3 = byStrippedId.get(stripped);
        if (hit3) return hit3;
      }
      // Tier 4: Canonical key match (date-stripped + dot/dash version normalized; never cross-matches distinct models)
      if (norm) {
        if (prov) {
          const hit4p = byProviderAndNorm.get(`${prov}::${norm}`);
          if (hit4p) return hit4p;
        }
        const hit4 = byNormalizedId.get(norm);
        if (hit4) return hit4;
      }
      return null;
    },
  };
}

function summarizeMatchedCatalogModel(m) {
  if (!m) return null;
  return {
    matchedId: m.id,
    name: cleanCatalogDisplayName(m.name, m.id),
    reasoning: Boolean(m.reasoning),
    input: Array.isArray(m.input) ? m.input : ["text"],
    contextWindow: typeof m.contextWindow === "number" ? m.contextWindow : 128000,
    maxTokens: typeof m.maxTokens === "number" ? m.maxTokens : 16384,
    cost: m.cost || { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 },
    thinkingLevelMap: m.thinkingLevelMap || undefined,
    compat: m.compat || undefined,
  };
}

// ============================================================================
// Pi-AI Runtime Container (Providers + Models + Auth + OAuth + Prefs + Stream)
// ============================================================================

export class PiRuntime {
  constructor({ dataDir = null, inlineProviders = null } = {}) {
    this.dataDir = dataDir;
    this.inlineProviders = inlineProviders;
    this.authPath = dataDir ? join(dataDir, "auth.json") : null;
    this.modelsPath = dataDir ? join(dataDir, "models.json") : null;
    this.legacyProvidersPath = dataDir ? join(dataDir, "providers.json") : null;
    this.prefsPath = dataDir ? join(dataDir, "prefs.json") : null;
    this.deviceIdPath = dataDir ? join(dataDir, ".device-id") : null;

    this.credentials = this.authPath ? new FileCredentialStore(this.authPath) : new piAi.InMemoryCredentialStore();
    this.models = piAi.createModels({ credentials: this.credentials });

    this._builtinProvidersMap = new Map();
    const builtins = [...piAi.builtinProviders()];
    if (piAi.googleAiUltraProvider && !builtins.some((p) => p.id === piAi.googleAiUltraProvider.id)) {
      builtins.push(piAi.googleAiUltraProvider);
    }
    for (const p of builtins) {
      this._builtinProvidersMap.set(p.id, p);
    }

    // Build static index from all built-in Pi-AI models
    const baseline = piAi.createModels();
    for (const p of builtins) baseline.setProvider(p);
    this._builtinModelsList = baseline.getModels();
    this._builtinIndex = buildBuiltinIndex(this._builtinModelsList);

    this._modelsConfig = { providers: {} };
    this._configError = null;
    this._oauthSessions = new Map();

    if (dataDir) {
      mkdirSync(dataDir, { recursive: true });
      this._migrateLegacyProvidersIfNeeded();
    }
    this.reload();
  }

  _getOrCreateDeviceId() {
    if (this.deviceIdPath && existsSync(this.deviceIdPath)) {
      try {
        const existing = readFileSync(this.deviceIdPath, "utf8").trim();
        if (existing) return existing;
      } catch {
        // regenerate below
      }
    }
    const id = randomUUID();
    if (this.deviceIdPath) {
      try {
        writeFileAtomically(this.deviceIdPath, id + "\n", 0o600);
      } catch {
        // ignore
      }
    }
    return id;
  }

  _migrateLegacyProvidersIfNeeded() {
    if (!this.modelsPath || !this.legacyProvidersPath) return;
    if (existsSync(this.modelsPath) || !existsSync(this.legacyProvidersPath)) return;
    try {
      const raw = JSON.parse(readFileSync(this.legacyProvidersPath, "utf8"));
      const providers = raw && typeof raw.providers === "object" ? raw.providers : {};
      const migrated = { providers: {} };
      for (const [id, p] of Object.entries(providers)) {
        if (!p || typeof p !== "object") continue;
        const entry = {};
        if (p.baseUrl) entry.baseUrl = p.baseUrl;
        if (p.api) entry.api = p.api;
        if (p.apiKey) entry.apiKey = p.apiKey;
        if (p.authHeader) entry.authHeader = true;
        if (p.headers && Object.keys(p.headers).length > 0) entry.headers = p.headers;
        if (p.compat && Object.keys(p.compat).length > 0) entry.compat = p.compat;
        if (Array.isArray(p.models) && p.models.length > 0) entry.models = p.models;
        migrated.providers[id] = entry;
      }
      if (Object.keys(migrated.providers).length > 0) {
        writeFileAtomically(this.modelsPath, JSON.stringify(migrated, null, 2) + "\n", 0o600);
      }
    } catch {
      // leave legacy untouched on error
    }
  }

  _readModelsConfigFile() {
    if (this.inlineProviders) {
      return { config: { providers: this.inlineProviders }, error: null };
    }
    if (!this.modelsPath || !existsSync(this.modelsPath)) {
      return { config: { providers: {} }, error: null };
    }
    try {
      const rawText = readFileSync(this.modelsPath, "utf8");
      const parsed = JSON.parse(stripJsonComments(rawText));
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
        return { config: null, error: "models.json must be a JSON object" };
      }
      const providers = parsed.providers && typeof parsed.providers === "object" && !Array.isArray(parsed.providers)
        ? parsed.providers
        : {};
      return { config: { ...parsed, providers }, error: null };
    } catch (err) {
      return { config: null, error: `Invalid models.json: ${err.message}` };
    }
  }

  reload() {
    const { config, error } = this._readModelsConfigFile();
    this._configError = error;
    this._modelsConfig = config || { providers: {} };

    this.models.clearProviders();
    for (const builtin of this._builtinProvidersMap.values()) {
      this.models.setProvider(builtin);
    }

    const configuredProviders = this._modelsConfig.providers || {};
    for (const [providerId, cfg] of Object.entries(configuredProviders)) {
      if (!cfg || typeof cfg !== "object") continue;
      try {
        const built = this._buildConfiguredProvider(providerId, cfg);
        if (built) this.models.setProvider(built);
      } catch (err) {
        this._configError = this._configError || `Provider "${providerId}": ${err.message}`;
      }
    }
  }

  _buildConfiguredProvider(providerId, cfg) {
    const builtin = this._builtinProvidersMap.get(providerId);
    const builtinModelsList = builtin && typeof builtin.getModels === "function" ? builtin.getModels() : [];
    const defaultApi = cfg.api || builtinModelsList[0]?.api || "openai-completions";
    const defaultBaseUrl = cfg.baseUrl || builtin?.baseUrl || builtinModelsList[0]?.baseUrl || "";
    const providerHeaders = cfg.headers && typeof cfg.headers === "object" ? cfg.headers : undefined;
    const providerCompat = cfg.compat && typeof cfg.compat === "object" ? cfg.compat : undefined;
    const modelOverrides = cfg.modelOverrides && typeof cfg.modelOverrides === "object" ? cfg.modelOverrides : {};

    const toProviderModel = (rawM) => {
      const id = String(rawM.id || "").trim();
      const matched = this._builtinIndex.match(providerId, id);
      const api = rawM.api || defaultApi || matched?.api || "openai-completions";
      const baseUrl = rawM.baseUrl || defaultBaseUrl || matched?.baseUrl || "";
      return {
        ...(matched ? {
          cost: matched.cost,
          input: matched.input,
          contextWindow: matched.contextWindow,
          maxTokens: matched.maxTokens,
          reasoning: matched.reasoning,
        } : {}),
        id,
        provider: providerId,
        type: "chat",
        name: rawM.name || (matched ? cleanCatalogDisplayName(matched.name, matched.id) : id),
        api,
        baseUrl,
        reasoning: typeof rawM.reasoning === "boolean" ? rawM.reasoning : Boolean(matched?.reasoning),
        input: Array.isArray(rawM.input) && rawM.input.length > 0 ? rawM.input : (matched?.input || ["text"]),
        cost: rawM.cost || matched?.cost || { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 },
        contextWindow: typeof rawM.contextWindow === "number" && rawM.contextWindow > 0
          ? rawM.contextWindow
          : (matched?.contextWindow || 128000),
        maxTokens: typeof rawM.maxTokens === "number" && rawM.maxTokens > 0
          ? rawM.maxTokens
          : (matched?.maxTokens || 16384),
        ...(rawM.headers ? { headers: rawM.headers } : {}),
        ...(rawM.thinkingLevelMap ? { thinkingLevelMap: rawM.thinkingLevelMap } : {}),
        ...(providerCompat || rawM.compat
          ? { compat: { ...(matched?.compat || {}), ...(providerCompat || {}), ...(rawM.compat || {}) } }
          : matched?.compat
            ? { compat: matched.compat }
            : {}),
      };
    };

    const mergedModels = [];
    const seenIds = new Set();

    if (builtin) {
      for (const bm of builtinModelsList) {
        const ov = modelOverrides[bm.id] || {};
        mergedModels.push({
          ...bm,
          provider: providerId,
          ...(defaultBaseUrl ? { baseUrl: defaultBaseUrl } : {}),
          ...(ov.name ? { name: ov.name } : {}),
          ...(typeof ov.reasoning === "boolean" ? { reasoning: ov.reasoning } : {}),
          ...(Array.isArray(ov.input) ? { input: ov.input } : {}),
          ...(ov.cost ? { cost: { ...bm.cost, ...ov.cost } } : {}),
          ...(typeof ov.contextWindow === "number" ? { contextWindow: ov.contextWindow } : {}),
          ...(typeof ov.maxTokens === "number" ? { maxTokens: ov.maxTokens } : {}),
          ...(ov.headers ? { headers: { ...(bm.headers || {}), ...ov.headers } } : {}),
          ...(ov.thinkingLevelMap ? { thinkingLevelMap: ov.thinkingLevelMap } : {}),
          ...(providerCompat || ov.compat
            ? { compat: { ...(bm.compat || {}), ...(providerCompat || {}), ...(ov.compat || {}) } }
            : {}),
        });
        seenIds.add(bm.id);
      }
    }

    if (Array.isArray(cfg.models)) {
      for (const rawM of cfg.models) {
        if (!rawM || typeof rawM.id !== "string" || !rawM.id.trim()) continue;
        const builtM = toProviderModel(rawM);
        const existingIdx = mergedModels.findIndex((x) => x.id === builtM.id);
        if (existingIdx >= 0) mergedModels[existingIdx] = builtM;
        else mergedModels.push(builtM);
        seenIds.add(builtM.id);
      }
    }

    const buildAuth = () => {
      const configKeyRaw = typeof cfg.apiKey === "string" ? cfg.apiKey.trim() : "";
      const hasConfigKey = configKeyRaw.length > 0;
      const customApiKeyAuth = {
        name: `${cfg.name || builtin?.name || providerId} API key`,
        async login(interaction) {
          const entered = await interaction.prompt({
            type: "secret",
            message: `Enter API key for ${cfg.name || providerId}`,
          });
          return { type: "api_key", key: String(entered || "").trim() };
        },
        async check({ ctx, credential, signal }) {
          if (credential?.key) return { type: "api_key", source: "auth.json" };
          if (hasConfigKey) {
            if (configKeyRaw.startsWith("!")) return { type: "api_key", source: "models.json (!cmd)" };
            const resolved = resolveSecretValue(configKeyRaw);
            if (resolved) return { type: "api_key", source: "models.json" };
          }
          if (builtin?.auth?.apiKey?.check) {
            return builtin.auth.apiKey.check({ ctx, credential, signal });
          }
          if (builtin?.auth?.apiKey?.resolve) {
            const r = await builtin.auth.apiKey.resolve({ ctx, credential, signal });
            if (r) return { type: "api_key", source: r.source };
          }
          // Keyless local servers (e.g. Ollama / LM Studio on localhost / 127.0.0.1 / LAN)
          if (!builtin && defaultBaseUrl && /^https?:\/\/(127\.0\.0\.1|localhost|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/i.test(defaultBaseUrl)) {
            return { type: "api_key", source: "local" };
          }
          return undefined;
        },
        async resolve({ ctx, credential, signal }) {
          const cmdCache = new Map();
          const resolvedHeaders = resolveHeaderMap(providerHeaders, cmdCache);
          const wrapAuth = (key, source) => {
            const headers = { ...(resolvedHeaders || {}) };
            if (cfg.authHeader && key) {
              headers.Authorization = `Bearer ${key}`;
            }
            return {
              auth: {
                apiKey: key,
                ...(Object.keys(headers).length > 0 ? { headers } : {}),
                ...(defaultBaseUrl ? { baseUrl: defaultBaseUrl } : {}),
              },
              source,
            };
          };
          if (credential?.key) {
            const resolved = resolveSecretValue(credential.key, cmdCache) || credential.key;
            return wrapAuth(resolved, "auth.json");
          }
          if (hasConfigKey) {
            const resolved = resolveSecretValue(configKeyRaw, cmdCache);
            if (resolved) return wrapAuth(resolved, "models.json");
          }
          if (builtin?.auth?.apiKey?.resolve) {
            const base = await builtin.auth.apiKey.resolve({ ctx, credential, signal });
            if (base) {
              return {
                ...base,
                auth: {
                  ...base.auth,
                  headers: { ...(base.auth?.headers || {}), ...(resolvedHeaders || {}) },
                  ...(defaultBaseUrl ? { baseUrl: defaultBaseUrl } : {}),
                },
              };
            }
          }
          if (!builtin && defaultBaseUrl) {
            return wrapAuth("not-needed", "local");
          }
          return undefined;
        },
      };

      return {
        apiKey: customApiKeyAuth,
        ...(builtin?.auth?.oauth ? { oauth: builtin.auth.oauth } : {}),
      };
    };

    const apiMap = {};
    const neededApis = new Set([defaultApi, ...mergedModels.map((m) => m.api)]);
    for (const apiId of neededApis) {
      const factory = API_STREAM_MAP[apiId];
      if (typeof factory === "function") apiMap[apiId] = factory();
      else if (factory) apiMap[apiId] = factory;
    }
    if (Object.keys(apiMap).length === 0) {
      apiMap["openai-completions"] = piAi.openAICompletionsApi();
    }

    return piAi.createProvider({
      id: providerId,
      name: cfg.name || builtin?.name || providerId,
      baseUrl: defaultBaseUrl || undefined,
      headers: providerHeaders,
      auth: buildAuth(),
      models: mergedModels,
      api: apiMap,
    });
  }

  // ==========================================================================
  // Catalog Snapshot (100% pi-android ProviderInfo + ModelInfo parity)
  // ==========================================================================

  async getCatalogSnapshot({ providerFilter = null, onlyAvailable = false } = {}) {
    const providersOut = [];
    const modelsOut = [];
    const customProvidersCfg = this._modelsConfig?.providers || {};

    const allProviders = this.models.getProviders();
    const authStatusByProvider = new Map();

    await Promise.all(
      allProviders.map(async (p) => {
        const storedCred = await this.credentials.read(p.id);
        let authCheck = undefined;
        try {
          authCheck = await this.models.checkAuth(p.id);
        } catch {
          authCheck = undefined;
        }
        const configured = Boolean(authCheck);
        const usingOAuth = authCheck?.type === "oauth" || storedCred?.type === "oauth";
        const offersOAuth = Boolean(p.auth?.oauth);
        const isSubscriptionOAuth = Boolean(p.auth?.oauth?.isSubscription);
        const usingSubscription = usingOAuth && isSubscriptionOAuth;
        const offersApiKey = Boolean(p.auth?.apiKey?.login);
        const hasAmbientAuth = Boolean(configured && !storedCred && !customProvidersCfg[p.id]?.apiKey);
        const isBuiltin = this._builtinProvidersMap.has(p.id);
        const customCfg = customProvidersCfg[p.id];
        const builtinDef = this._builtinProvidersMap.get(p.id);
        const providerModels = this.models.getModels(p.id);

        authStatusByProvider.set(p.id, configured);

        providersOut.push({
          id: p.id,
          name: p.name || p.id,
          builtin: isBuiltin,
          configured,
          usingOAuth,
          usingSubscription,
          source: authCheck?.source || (storedCred ? (usingOAuth ? "OAuth" : "auth.json") : ""),
          offersSubscription: offersOAuth && isSubscriptionOAuth,
          offersWebLogin: offersOAuth && !isSubscriptionOAuth,
          offersApiKey: offersApiKey || !isBuiltin,
          hasAmbientAuth,
          oauthLabel: p.auth?.oauth?.loginLabel || p.auth?.oauth?.name || "",
          signedInLabel: p.auth?.oauth?.signedInLabel || "",
          custom: !isBuiltin,
          overridesBuiltin: isBuiltin && Boolean(customCfg),
          customBaseUrl: customCfg?.baseUrl || "",
          defaultBaseUrl: p.baseUrl || builtinDef?.baseUrl || providerModels[0]?.baseUrl || "",
          defaultApi: customCfg?.api || providerModels[0]?.api || "openai-completions",
          modelCount: providerModels.length,
        });
      }),
    );

    const targetModels = providerFilter ? this.models.getModels(providerFilter) : this.models.getModels();
    for (const m of targetModels) {
      const available = Boolean(authStatusByProvider.get(m.provider));
      if (onlyAvailable && !available) continue;
      modelsOut.push({
        provider: m.provider,
        id: m.id,
        name: m.name || m.id,
        api: m.api || "openai-completions",
        baseUrl: m.baseUrl || "",
        reasoning: Boolean(m.reasoning),
        acceptsImages: Array.isArray(m.input) && m.input.includes("image"),
        input: Array.isArray(m.input) ? m.input : ["text"],
        contextWindow: typeof m.contextWindow === "number" ? m.contextWindow : 128000,
        maxTokens: typeof m.maxTokens === "number" ? m.maxTokens : 16384,
        cost: m.cost || { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 },
        thinkingLevelMap: m.thinkingLevelMap || null,
        supportedThinkingLevels: supportedThinkingLevelsOf(m),
        compat: m.compat || null,
        available,
      });
    }

    return {
      piAiVersion: piAi.PI_AI_VERSION || "1.10.0",
      configError: this._configError,
      providers: providersOut,
      models: modelsOut,
      prefs: this.getPrefs(),
    };
  }

  // ==========================================================================
  // Transactional `models.json` Management
  // ==========================================================================

  getModelsConfig() {
    const rawText = this.modelsPath && existsSync(this.modelsPath)
      ? readFileSync(this.modelsPath, "utf8")
      : JSON.stringify(this._modelsConfig, null, 2);
    return {
      config: this._modelsConfig,
      rawText,
      error: this._configError,
    };
  }

  _writeModelsConfigTransactionally(nextObj) {
    if (!this.modelsPath) {
      this.inlineProviders = nextObj.providers || {};
      this.reload();
      return { ok: true, config: this._modelsConfig };
    }
    const prevExisted = existsSync(this.modelsPath);
    const prevRaw = prevExisted ? readFileSync(this.modelsPath, "utf8") : null;
    try {
      const serialized = JSON.stringify(nextObj, null, 2) + "\n";
      writeFileAtomically(this.modelsPath, serialized, 0o600);
      this.reload();
      if (this._configError) {
        throw new Error(this._configError);
      }
      return { ok: true, config: this._modelsConfig };
    } catch (err) {
      if (prevExisted && prevRaw !== null) {
        writeFileAtomically(this.modelsPath, prevRaw, 0o600);
      }
      this.reload();
      throw err;
    }
  }

  setModelsConfig(rawOrObj) {
    let parsed;
    if (typeof rawOrObj === "string") {
      parsed = JSON.parse(stripJsonComments(rawOrObj));
    } else if (rawOrObj && typeof rawOrObj === "object") {
      parsed = rawOrObj;
    } else {
      throw new Error("Config must be a JSON object or JSONC string");
    }
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("Root of models.json must be a JSON object");
    }
    if (parsed.providers && (typeof parsed.providers !== "object" || Array.isArray(parsed.providers))) {
      throw new Error("models.json 'providers' must be an object");
    }
    return this._writeModelsConfigTransactionally({
      ...parsed,
      providers: parsed.providers || {},
    });
  }

  setProviderConfig(providerId, entry) {
    const id = String(providerId || "").trim();
    if (!id) throw new Error("providerId is required");
    if (!entry || typeof entry !== "object" || Array.isArray(entry)) {
      throw new Error("provider entry must be a JSON object");
    }
    const next = {
      ...(this._modelsConfig || {}),
      providers: {
        ...(this._modelsConfig?.providers || {}),
        [id]: entry,
      },
    };
    return this._writeModelsConfigTransactionally(next);
  }

  removeProviderConfig(providerId) {
    const id = String(providerId || "").trim();
    if (!id) throw new Error("providerId is required");
    const nextProviders = { ...(this._modelsConfig?.providers || {}) };
    delete nextProviders[id];
    const next = {
      ...(this._modelsConfig || {}),
      providers: nextProviders,
    };
    return this._writeModelsConfigTransactionally(next);
  }

  // ==========================================================================
  // Credentials (API Key + Real Pi-AI OAuth Flows)
  // ==========================================================================

  async setApiKey(providerId, apiKey) {
    const id = String(providerId || "").trim();
    const key = String(apiKey || "").trim();
    if (!id) throw new Error("providerId is required");
    if (!key) throw new Error("apiKey cannot be empty");
    const provider = this.models.getProvider(id);
    if (!provider) throw new Error(`Unknown provider: ${id}`);
    await this.credentials.modify(id, async () => ({
      type: "api_key",
      key,
    }));
    return { ok: true, providerId: id };
  }

  async logout(providerId) {
    const id = String(providerId || "").trim();
    if (!id) throw new Error("providerId is required");
    await this.models.logout(id);
    return { ok: true, providerId: id };
  }

  startOAuthLogin(providerId) {
    const id = String(providerId || "").trim();
    const provider = this.models.getProvider(id);
    if (!provider) throw new Error(`Unknown provider: ${id}`);
    if (!provider.auth?.oauth) throw new Error(`Provider "${provider.name || id}" does not support OAuth login`);

    // Abort any stale login for the same provider
    for (const [oldId, sess] of this._oauthSessions.entries()) {
      if (sess.providerId === id && (sess.status === "pending" || sess.status === "waiting_input")) {
        sess.abortController.abort();
        this._oauthSessions.delete(oldId);
      }
    }

    const loginId = randomUUID();
    const abortController = new AbortController();
    const session = {
      loginId,
      providerId: id,
      providerName: provider.name || id,
      status: "pending",
      url: null,
      instructions: null,
      deviceCode: null,
      verificationUri: null,
      message: "Starting sign-in…",
      error: null,
      prompt: null,
      _resolvePrompt: null,
      _rejectPrompt: null,
      abortController,
      updatedAt: Date.now(),
    };
    this._oauthSessions.set(loginId, session);

    const interaction = {
      signal: abortController.signal,
      notify(event) {
        session.updatedAt = Date.now();
        if (!event || typeof event !== "object") return;
        if (event.type === "auth_url") {
          session.url = event.url || session.url;
          session.instructions = event.instructions || session.instructions;
          session.message = event.instructions || "Open link in browser to authorize";
        } else if (event.type === "device_code") {
          session.deviceCode = event.userCode || null;
          session.verificationUri = event.verificationUri || null;
          session.url = event.verificationUri || session.url;
          session.message = `Enter code ${event.userCode} at ${event.verificationUri}`;
        } else if (event.type === "progress" || event.type === "info") {
          if (event.message) session.message = event.message;
        }
      },
      prompt(promptSpec) {
        return new Promise((resolve, reject) => {
          session.updatedAt = Date.now();
          session.status = "waiting_input";
          session.prompt = {
            type: promptSpec.type || "text",
            message: promptSpec.message || "",
            placeholder: promptSpec.placeholder || "",
            options: Array.isArray(promptSpec.options) ? promptSpec.options : [],
          };
          session._resolvePrompt = (val) => {
            session.prompt = null;
            session._resolvePrompt = null;
            session._rejectPrompt = null;
            session.status = "pending";
            session.updatedAt = Date.now();
            resolve(val);
          };
          session._rejectPrompt = (err) => {
            session.prompt = null;
            session._resolvePrompt = null;
            session._rejectPrompt = null;
            reject(err);
          };
          const onAbort = () => {
            if (session._rejectPrompt) session._rejectPrompt(new Error("Cancelled"));
          };
          if (promptSpec.signal) {
            if (promptSpec.signal.aborted) {
              onAbort();
              return;
            }
            promptSpec.signal.addEventListener("abort", onAbort, { once: true });
          }
          abortController.signal.addEventListener("abort", onAbort, { once: true });
        });
      },
    };

    this.models
      .login(id, "oauth", interaction, {
        agentName: "codex-android",
        getDeviceId: () => this._getOrCreateDeviceId(),
      })
      .then(() => {
        session.status = "completed";
        session.prompt = null;
        session.message = provider.auth?.oauth?.signedInLabel || `Connected to ${provider.name || id}`;
        session.updatedAt = Date.now();
      })
      .catch((err) => {
        if (abortController.signal.aborted) {
          session.status = "cancelled";
          session.error = null;
          session.message = "Sign-in cancelled";
        } else {
          session.status = "failed";
          session.error = err?.message || String(err);
          session.message = session.error;
        }
        session.prompt = null;
        session.updatedAt = Date.now();
      });

    return this._serializeOAuthSession(session);
  }

  getOAuthStatus(loginId) {
    const s = this._oauthSessions.get(loginId);
    if (!s) return null;
    return this._serializeOAuthSession(s);
  }

  submitOAuthPrompt(loginId, value) {
    const s = this._oauthSessions.get(loginId);
    if (!s) throw new Error("Unknown OAuth session");
    if (!s._resolvePrompt) throw new Error("No input prompt is currently pending");
    s._resolvePrompt(String(value ?? "").trim());
    return this._serializeOAuthSession(s);
  }

  cancelOAuth(loginId) {
    const s = this._oauthSessions.get(loginId);
    if (!s) return { ok: true };
    s.abortController.abort();
    s.status = "cancelled";
    s.prompt = null;
    s.updatedAt = Date.now();
    return this._serializeOAuthSession(s);
  }

  _serializeOAuthSession(s) {
    return {
      loginId: s.loginId,
      providerId: s.providerId,
      providerName: s.providerName,
      status: s.status,
      url: s.url,
      instructions: s.instructions,
      deviceCode: s.deviceCode,
      verificationUri: s.verificationUri,
      message: s.message,
      error: s.error,
      prompt: s.prompt,
    };
  }

  // ==========================================================================
  // Preferences (`prefs.json`: scopedModels, modelThinkingLevels, cacheRetention)
  // ==========================================================================

  getPrefs() {
    const defaults = {
      scopedModels: [],
      modelThinkingLevels: {},
      cacheRetention: "short",
    };
    if (!this.prefsPath || !existsSync(this.prefsPath)) return defaults;
    try {
      const parsed = JSON.parse(readFileSync(this.prefsPath, "utf8"));
      return {
        scopedModels: Array.isArray(parsed?.scopedModels) ? parsed.scopedModels.filter((x) => typeof x === "string") : [],
        modelThinkingLevels: parsed?.modelThinkingLevels && typeof parsed.modelThinkingLevels === "object"
          ? parsed.modelThinkingLevels
          : {},
        cacheRetention: ["none", "short", "long"].includes(parsed?.cacheRetention) ? parsed.cacheRetention : "short",
      };
    } catch {
      return defaults;
    }
  }

  updatePrefs(patch) {
    const cur = this.getPrefs();
    const next = {
      scopedModels: Array.isArray(patch?.scopedModels)
        ? patch.scopedModels.filter((x) => typeof x === "string" && x.trim())
        : cur.scopedModels,
      modelThinkingLevels: patch?.modelThinkingLevels && typeof patch.modelThinkingLevels === "object"
        ? { ...patch.modelThinkingLevels }
        : cur.modelThinkingLevels,
      cacheRetention: ["none", "short", "long"].includes(patch?.cacheRetention)
        ? patch.cacheRetention
        : cur.cacheRetention,
    };
    if (this.prefsPath) {
      writeFileAtomically(this.prefsPath, JSON.stringify(next, null, 2) + "\n", 0o600);
    }
    return next;
  }

  // ==========================================================================
  // Probe & MatchCatalog (1:1 parity with pi-android modelconfig.mjs)
  // ==========================================================================

  matchCatalog({ providerId = "", modelIds = [] } = {}) {
    const matched = {};
    for (const rawId of Array.isArray(modelIds) ? modelIds : []) {
      const id = String(rawId || "").trim();
      if (!id) continue;
      const hit = this._builtinIndex.match(providerId, id);
      if (hit) matched[id] = summarizeMatchedCatalogModel(hit);
    }
    return { matched };
  }

  async probeProvider({ providerId = "", baseUrl = "", api = "openai-completions", apiKey = "", headers = {}, authHeader = false } = {}) {
    const cleanBase = String(baseUrl || "").trim().replace(/\/+$/, "");
    if (!cleanBase) throw new Error("baseUrl is required to probe models");
    const proto = String(api || "openai-completions").trim().toLowerCase();
    if (proto === "bedrock-converse-stream") {
      throw new Error("AWS Bedrock requires SigV4 signing; add model IDs manually.");
    }

    const cmdCache = new Map();
    let resolvedKey = resolveSecretValue(apiKey, cmdCache);
    if (!resolvedKey && providerId) {
      try {
        const authRes = await this.models.getAuth(providerId);
        resolvedKey = authRes?.auth?.apiKey;
      } catch {
        // ignore
      }
    }

    const reqHeaders = {
      accept: "application/json",
      ...(resolveHeaderMap(headers, cmdCache) || {}),
    };
    const hasHeaderCI = (name) => Object.keys(reqHeaders).some((k) => k.toLowerCase() === name.toLowerCase());

    const isAnthropic = proto === "anthropic-messages";
    const isGemini = proto === "google-generative-ai" || proto === "google-interactions" || proto === "google-gemini-cli" || proto === "google-vertex";
    let pathNoSlash = "";
    try {
      pathNoSlash = new URL(cleanBase).pathname.replace(/\/+$/, "");
    } catch {
      pathNoSlash = cleanBase;
    }
    const endsWithModels = /\/models$/i.test(pathNoSlash);
    const endsWithVersion = /\/v\d+(?:beta\d*|alpha\d*)?$/i.test(pathNoSlash);

    const candidateUrls = [];
    const addUrl = (u) => { if (u && !candidateUrls.includes(u)) candidateUrls.push(u); };
    if (isAnthropic) {
      if (endsWithModels) addUrl(cleanBase);
      else if (endsWithVersion) addUrl(`${cleanBase}/models`);
      else {
        addUrl(`${cleanBase}/v1/models`);
        addUrl(`${cleanBase}/models`);
      }
      if (!hasHeaderCI("anthropic-version")) reqHeaders["anthropic-version"] = "2023-06-01";
      if (resolvedKey) {
        if (authHeader) {
          if (!hasHeaderCI("authorization")) reqHeaders.authorization = `Bearer ${resolvedKey}`;
        } else if (!hasHeaderCI("x-api-key") && !hasHeaderCI("authorization")) {
          reqHeaders["x-api-key"] = resolvedKey;
        }
      }
    } else if (isGemini) {
      if (endsWithModels) addUrl(cleanBase);
      else if (endsWithVersion) addUrl(`${cleanBase}/models`);
      else {
        addUrl(`${cleanBase}/v1beta/models`);
        addUrl(`${cleanBase}/models`);
        addUrl(`${cleanBase}/v1/models`);
      }
      if (resolvedKey) {
        if (authHeader) {
          if (!hasHeaderCI("authorization")) reqHeaders.authorization = `Bearer ${resolvedKey}`;
        } else if (!hasHeaderCI("x-goog-api-key") && !hasHeaderCI("authorization")) {
          reqHeaders["x-goog-api-key"] = resolvedKey;
        }
      }
    } else {
      if (endsWithModels) addUrl(cleanBase);
      else {
        addUrl(`${cleanBase}/models`);
        if (!endsWithVersion) addUrl(`${cleanBase}/v1/models`);
      }
      if (resolvedKey && !hasHeaderCI("authorization")) {
        reqHeaders.authorization = `Bearer ${resolvedKey}`;
      }
    }

    const posNum = (...vals) => {
      for (const v of vals) {
        const n = typeof v === "number" ? v : (typeof v === "string" && v.trim() ? Number(v) : NaN);
        if (Number.isFinite(n) && n > 0) return Math.round(n);
      }
      return null;
    };
    const toPerMillion = (v) => {
      const n = typeof v === "number" ? v : (typeof v === "string" && v.trim() ? Number(v) : NaN);
      if (!Number.isFinite(n) || n < 0) return null;
      // OpenRouter / LiteLLM pricing is per-token (e.g. 0.000003); convert to $/1M tokens when < 0.01
      return n > 0 && n < 0.01 ? Number((n * 1_000_000).toFixed(6)) : n;
    };

    let lastErr = new Error("Unable to reach /models endpoint");
    for (const probeUrl of candidateUrls) {
      const ac = new AbortController();
      const timer = setTimeout(() => ac.abort(), PROBE_TIMEOUT_MS);
      try {
        const resp = await fetch(probeUrl, { method: "GET", headers: reqHeaders, signal: ac.signal });
        const text = await resp.text();
        if (Buffer.byteLength(text, "utf8") > PROBE_MAX_BODY_BYTES) {
          throw new Error("Probe response exceeded 8 MiB limit");
        }
        if (!resp.ok) {
          const err = new Error(`HTTP ${resp.status}: ${text.slice(0, 240)}`);
          lastErr = err;
          if (resp.status === 401 || resp.status === 403 || resp.status === 429) {
            throw err;
          }
          continue;
        }
        const parsed = JSON.parse(text);
        const rawItems = Array.isArray(parsed?.data)
          ? parsed.data
          : Array.isArray(parsed?.models)
            ? parsed.models
            : Array.isArray(parsed?.items)
              ? parsed.items
              : Array.isArray(parsed?.result)
                ? parsed.result
                : Array.isArray(parsed)
                  ? parsed
                  : null;
        if (!rawItems) {
          lastErr = new Error("Unrecognized /models JSON response shape");
          continue;
        }

        const out = [];
        const seen = new Set();
        for (const item of rawItems) {
          let rawId = "";
          if (typeof item === "string") rawId = item.trim();
          else if (item && typeof item === "object") {
            rawId = String(item.id || item.model || item.name || "").trim();
          }
          const id = rawId.startsWith("models/") ? rawId.slice(7).trim() : rawId;
          if (!id || seen.has(id)) continue;
          seen.add(id);

          const catalogHit = this._builtinIndex.match(providerId, id);
          const caps = item && typeof item === "object" ? item.capabilities : null;
          const limits = item && typeof item === "object" ? (item.limits || item.limit || caps?.limits) : null;
          const topProv = item && typeof item === "object" ? item.top_provider : null;
          const pricing = item && typeof item === "object" ? (item.pricing || item.cost) : null;

          const rawCtx = posNum(
            item?.context_window, item?.contextWindow, item?.context_length, item?.contextLength,
            item?.max_context_length, item?.max_context_tokens, item?.inputTokenLimit, item?.input_token_limit,
            limits?.context, limits?.context_window, limits?.max_context_window_tokens,
            topProv?.context_length,
          );
          const rawMax = posNum(
            item?.max_completion_tokens, item?.maxCompletionTokens, item?.outputTokenLimit, item?.output_token_limit,
            item?.max_output_tokens, item?.maxOutputTokens, item?.max_tokens, item?.maxTokens,
            limits?.output, limits?.max_output_tokens,
            topProv?.max_completion_tokens,
          );

          const rawDisplay = typeof item === "object" && item
            ? (item.display_name || item.displayName || (item.name && item.name !== rawId ? item.name : ""))
            : "";
          const cleanUpstreamName = rawDisplay ? cleanCatalogDisplayName(rawDisplay, id) : "";
          const cleanCatalogName = catalogHit ? cleanCatalogDisplayName(catalogHit.name, catalogHit.id) : "";

          // Detect image input capability from upstream modalities/architecture/capabilities
          const modalityTokens = [];
          const collectTokens = (v) => {
            if (Array.isArray(v)) v.forEach((x) => modalityTokens.push(String(x || "").toLowerCase()));
            else if (typeof v === "string") v.toLowerCase().split(/[\s,/+->]+/).forEach((x) => { if (x) modalityTokens.push(x); });
          };
          collectTokens(item?.input_modalities);
          collectTokens(item?.architecture?.input_modalities);
          collectTokens(item?.architecture?.modality);
          collectTokens(item?.modalities?.input);
          const upstreamVision = Boolean(
            caps?.supports?.vision === true ||
            caps?.vision === true ||
            item?.vision === true ||
            modalityTokens.some((t) => t === "image" || t === "images" || t === "vision" || t === "image_url" || t === "multimodal")
          );
          const inputList = upstreamVision
            ? ["text", "image"]
            : (Array.isArray(catalogHit?.input) && catalogHit.input.length > 0 ? catalogHit.input : ["text"]);

          const upstreamReasoning =
            typeof item?.reasoning === "boolean" ? item.reasoning
              : typeof item?.thinking === "boolean" ? item.thinking
                : typeof caps?.reasoning === "boolean" ? caps.reasoning
                  : null;
          const reasoning = upstreamReasoning !== null
            ? upstreamReasoning
            : Boolean(catalogHit?.reasoning || /(?:^|[-_/])(r1|o1|o3|o4|qwq|reasoner|thinking)(?:$|[-_/])|opus-4|sonnet-4|gemini-2\.5|gemini-3/i.test(id));

          const upstreamCost = pricing && typeof pricing === "object"
            ? {
                input: toPerMillion(pricing.prompt ?? pricing.input) ?? (catalogHit?.cost?.input || 0),
                output: toPerMillion(pricing.completion ?? pricing.output) ?? (catalogHit?.cost?.output || 0),
                cacheRead: toPerMillion(pricing.input_cache_read ?? pricing.cacheRead ?? pricing.cache_read) ?? (catalogHit?.cost?.cacheRead || 0),
                cacheWrite: toPerMillion(pricing.input_cache_write ?? pricing.cacheWrite ?? pricing.cache_write) ?? (catalogHit?.cost?.cacheWrite || 0),
              }
            : (catalogHit?.cost || { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 });

          out.push({
            id,
            name: cleanUpstreamName || cleanCatalogName || id,
            reasoning,
            input: inputList,
            contextWindow: rawCtx || catalogHit?.contextWindow || 128000,
            maxTokens: rawMax || catalogHit?.maxTokens || 16384,
            cost: upstreamCost,
            thinkingLevelMap: catalogHit?.thinkingLevelMap || undefined,
            matchedCatalog: Boolean(catalogHit),
            matchedCatalogId: catalogHit?.id || undefined,
          });
        }
        return { url: probeUrl, models: out };
      } catch (err) {
        lastErr = err;
        if (err?.message && /^HTTP (401|403|429):/.test(err.message)) {
          throw err;
        }
      } finally {
        clearTimeout(timer);
      }
    }
    throw lastErr;
  }

  // ==========================================================================
  // Real `@earendil-works/pi-ai` Codex Responses Execution Bridge
  // ==========================================================================

  resolveModelForRequest(providerId, modelId) {
    const provider = this.models.getProvider(providerId);
    if (!provider) return null;
    const exact = this.models.getModel(providerId, modelId);
    if (exact) return exact;

    // Synthesize ad-hoc model on an existing provider (e.g. OpenRouter or custom endpoint)
    const sample = this.models.getModels(providerId)[0];
    const matched = this._builtinIndex.match(providerId, modelId);
    return {
      id: modelId,
      name: matched ? cleanCatalogDisplayName(matched.name, matched.id) : modelId,
      api: sample?.api || matched?.api || "openai-completions",
      provider: providerId,
      baseUrl: provider.baseUrl || sample?.baseUrl || matched?.baseUrl || "",
      reasoning: Boolean(matched?.reasoning),
      input: matched?.input || ["text", "image"],
      cost: matched?.cost || { input: 0, output: 0, cacheRead: 0, cacheWrite: 0 },
      contextWindow: matched?.contextWindow || 128000,
      maxTokens: matched?.maxTokens || 16384,
      ...(matched?.thinkingLevelMap ? { thinkingLevelMap: matched.thinkingLevelMap } : {}),
      ...(sample?.compat || matched?.compat ? { compat: { ...(matched?.compat || {}), ...(sample?.compat || {}) } } : {}),
      type: "chat",
    };
  }

  _buildPiContext(body, model, toolCatalog, reasoningCache) {
    const normalized = normalizeResponsesInput(body, toolCatalog, reasoningCache);
    const systemParts = [];
    const messages = [];
    const callIdToName = new Map();
    const now = Date.now();

    const emptyUsage = {
      input: 0,
      output: 0,
      cacheRead: 0,
      cacheWrite: 0,
      totalTokens: 0,
      cost: { input: 0, output: 0, cacheRead: 0, cacheWrite: 0, total: 0 },
    };

    const ensureAssistant = () => {
      const prev = messages[messages.length - 1];
      if (prev && prev.role === "assistant") return prev;
      const msg = {
        role: "assistant",
        content: [],
        api: model.api,
        provider: model.provider,
        model: model.id,
        usage: emptyUsage,
        stopReason: "stop",
        timestamp: now,
      };
      messages.push(msg);
      return msg;
    };

    const convertParts = (parts) => {
      const out = [];
      for (const p of parts) {
        if (p.type === "text" && p.text) {
          out.push({ type: "text", text: p.text });
        } else if (p.type === "image" && p.url) {
          const parsed = parseDataUri(p.url);
          if (parsed) {
            out.push({ type: "image", data: parsed.data, mimeType: parsed.mediaType });
          } else {
            out.push({ type: "text", text: `[Image URL: ${p.url}]` });
          }
        }
      }
      return out;
    };

    for (const m of normalized) {
      if (m.role === "system") {
        const txt = m.parts.filter((p) => p.type === "text").map((p) => p.text).join("\n");
        if (txt) systemParts.push(txt);
        continue;
      }
      if (m.role === "assistant_reasoning") {
        if (m.text || m.signature) {
          const asst = ensureAssistant();
          asst.content.push({
            type: "thinking",
            thinking: m.text || "",
            ...(m.signature ? { thinkingSignature: m.signature } : {}),
          });
        }
        continue;
      }
      if (m.role === "assistant_tool_call") {
        callIdToName.set(m.callId, m.name);
        let args = {};
        try {
          const parsed = JSON.parse(m.arguments || "{}");
          if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
            args = parsed;
          } else if (parsed !== undefined && parsed !== null) {
            args = { input: parsed };
          }
        } catch {
          args = m.arguments ? { input: String(m.arguments) } : {};
        }
        const asst = ensureAssistant();
        const hasThinking = asst.content.some((b) => b.type === "thinking");
        if (!hasThinking && m.cachedReasoning && (m.cachedReasoning.text || m.cachedReasoning.signature)) {
          asst.content.push({
            type: "thinking",
            thinking: m.cachedReasoning.text || "",
            ...(m.cachedReasoning.signature ? { thinkingSignature: m.cachedReasoning.signature } : {}),
          });
        }
        asst.content.push({
          type: "toolCall",
          id: m.callId,
          name: m.name,
          arguments: args,
          ...(m.cachedReasoning?.thoughtSignature ? { thoughtSignature: m.cachedReasoning.thoughtSignature } : {}),
        });
        asst.stopReason = "toolUse";
        continue;
      }
      if (m.role === "tool") {
        const content = [];
        if (m.output) content.push({ type: "text", text: m.output });
        if (Array.isArray(m.images)) {
          for (const img of m.images) {
            const parsed = parseDataUri(img.url);
            if (parsed) content.push({ type: "image", data: parsed.data, mimeType: parsed.mediaType });
          }
        }
        if (content.length === 0) content.push({ type: "text", text: "(empty)" });
        messages.push({
          role: "toolResult",
          toolCallId: m.callId,
          toolName: callIdToName.get(m.callId) || m.callId || "tool",
          content,
          isError: false,
          timestamp: now,
        });
        continue;
      }
      if (m.role === "assistant") {
        const textParts = m.parts.filter((p) => p.type === "text" && p.text);
        if (textParts.length > 0) {
          const asst = ensureAssistant();
          for (const p of textParts) {
            asst.content.push({ type: "text", text: p.text });
          }
        }
        continue;
      }
      // user
      const parts = convertParts(m.parts);
      if (parts.length > 0) {
        messages.push({ role: "user", content: parts, timestamp: now });
      }
    }

    const cleanedMessages = messages.filter(
      (msg) => msg.role !== "assistant" || (Array.isArray(msg.content) && msg.content.length > 0),
    );

    return {
      ...(systemParts.length > 0 ? { systemPrompt: systemParts.join("\n\n") } : {}),
      messages: cleanedMessages,
      ...(toolCatalog.functions.length > 0
        ? {
            tools: toolCatalog.functions.map((fn) => ({
              name: fn.name,
              description: fn.description || "",
              parameters: fn.parameters || { type: "object", properties: {} },
            })),
          }
        : {}),
    };
  }

  _resolveReasoningLevel(body, model) {
    if (!model?.reasoning) return undefined;
    const prefs = this.getPrefs();
    const prefKey = `${model.provider}/${model.id}`;
    const rawEffort = body?.reasoning?.effort || prefs.modelThinkingLevels?.[prefKey];
    if (!rawEffort) return undefined;
    const normalized = String(rawEffort).trim().toLowerCase();
    const mapped =
      normalized === "none"
        ? "off"
        : normalized === "persistent" || normalized === "ultra"
          ? "high"
          : normalized;
    if (!THINKING_ORDER.includes(mapped)) return undefined;
    if (mapped === "off") return undefined;
    try {
      const clamped = piAi.clampThinkingLevel(model, mapped);
      return clamped === "off" ? undefined : clamped;
    } catch {
      return mapped;
    }
  }

  async executeResponsesRequest({
    providerId,
    body,
    emitter,
    stream,
    res,
    signal,
    reasoningCache,
    webSearchExecutor,
    webOpenExecutor,
    maxWebHops = 5,
  }) {
    const model = this.resolveModelForRequest(providerId, body.model);
    if (!model) {
      const err = new Error(`Channel B provider "${providerId}" not found in Pi-AI runtime`);
      err.classified = classifyUpstreamError(err, { status: 404 });
      throw err;
    }

    const toolCatalog = buildToolCatalog(body);
    const piContext = this._buildPiContext(body, model, toolCatalog, reasoningCache);
    const prefs = this.getPrefs();
    const reasoning = this._resolveReasoningLevel(body, model);
    const activeProxy =
      process.env.HTTPS_PROXY ||
      process.env.https_proxy ||
      process.env.HTTP_PROXY ||
      process.env.http_proxy ||
      process.env.ALL_PROXY ||
      process.env.all_proxy ||
      "";

    const REQUEST_TIMEOUT_MS = 180_000;
    const STREAM_IDLE_TIMEOUT_MS = 120_000;
    const POST_START_KEEPALIVE_DELAY_MS = 2_500;

    let headersSent = false;
    let keepaliveTimer = null;
    let postStartFlushTimer = null;

    const clearPostStartTimer = () => {
      if (postStartFlushTimer) {
        clearTimeout(postStartFlushTimer);
        postStartFlushTimer = null;
      }
    };

    const ensureStreamStarted = () => {
      clearPostStartTimer();
      if (stream && !headersSent) {
        res.writeHead(200, {
          "content-type": "text/event-stream; charset=utf-8",
          "cache-control": "no-cache, no-transform",
          connection: "keep-alive",
          "x-accel-buffering": "no",
          "x-reasoning-included": "true",
        });
        headersSent = true;
        emitter.start();
        keepaliveTimer = setInterval(() => emitter.writeKeepalive(), 10_000);
      }
    };

    const compatMode = {
      forceReasoningContent: false,
      stripReasoningContent: false,
      stripDeveloperRole: false,
      stripOptionalParams: false,
    };

    const buildClassifiedError = (rawErr, status, headers) => {
      const classified = classifyUpstreamError(rawErr, { status, headers, activeProxy });
      const err = new Error(classified.message);
      err.classified = classified;
      return { err, classified };
    };

    const maybeEnableCompatRecovery = (rawText, status) => {
      if (status !== 400 && status !== 422 && !/\b(?:400|422)\b/.test(rawText)) return false;
      const lower = String(rawText || "").toLowerCase();
      if (
        !compatMode.forceReasoningContent &&
        lower.includes("reasoning_content") &&
        (lower.includes("must be passed") || lower.includes("missing") || lower.includes("required"))
      ) {
        compatMode.forceReasoningContent = true;
        return true;
      }
      if (!compatMode.stripReasoningContent && lower.includes("reasoning_content")) {
        compatMode.stripReasoningContent = true;
        return true;
      }
      if (!compatMode.stripDeveloperRole && lower.includes("developer") && lower.includes("role")) {
        compatMode.stripDeveloperRole = true;
        return true;
      }
      if (
        !compatMode.stripOptionalParams &&
        /(?:reasoning_effort|enable_thinking|stream_options|parallel_tool_calls|response_format|thinking\b)/i.test(lower)
      ) {
        compatMode.stripOptionalParams = true;
        return true;
      }
      return false;
    };

    try {
      for (let hop = 0; hop <= maxWebHops; hop++) {
        let finalMessage = null;
        const hopGatewayToolCalls = [];
        const startedExternalTools = new Map();
        const maxTransientRetries = 1;
        let transientRetriesUsed = 0;
        let compatRecovered = false;

        for (;;) {
          let emittedVisibleOutput = false;
          let upstreamStatus = null;
          let upstreamHeaders = null;
          let idleTimedOut = false;
          let idleTimer = null;

          const attemptAbort = new AbortController();
          const onOuterAbort = () => attemptAbort.abort();
          if (signal) {
            if (signal.aborted) {
              attemptAbort.abort();
            } else {
              signal.addEventListener("abort", onOuterAbort, { once: true });
            }
          }

          const resetIdleTimer = () => {
            if (idleTimer) clearTimeout(idleTimer);
            idleTimer = setTimeout(() => {
              idleTimedOut = true;
              attemptAbort.abort();
            }, STREAM_IDLE_TIMEOUT_MS);
          };

          const streamOpts = {
            signal: attemptAbort.signal,
            timeoutMs: REQUEST_TIMEOUT_MS,
            maxRetries: 0,
            cacheRetention: prefs.cacheRetention || "short",
            ...(reasoning && !compatMode.stripOptionalParams ? { reasoning } : {}),
            ...(typeof body.max_output_tokens === "number" && body.max_output_tokens > 0
              ? { maxTokens: body.max_output_tokens }
              : {}),
            ...(typeof body.temperature === "number" ? { temperature: body.temperature } : {}),
            onResponse: (resp) => {
              if (resp && typeof resp === "object") {
                if (typeof resp.status === "number") upstreamStatus = resp.status;
                if (resp.headers) upstreamHeaders = resp.headers;
              }
            },
            onPayload: (payload, targetModel) => {
              if (!payload || typeof payload !== "object" || !Array.isArray(payload.messages)) {
                return undefined;
              }
              const patched = { ...payload };
              const shouldEnsureReasoningField =
                compatMode.forceReasoningContent || (!compatMode.stripReasoningContent && Boolean(targetModel?.reasoning));
              patched.messages = payload.messages.map((msg) => {
                if (!msg || typeof msg !== "object") return msg;
                let nextMsg = msg;
                if (compatMode.stripDeveloperRole && nextMsg.role === "developer") {
                  nextMsg = { ...nextMsg, role: "system" };
                }
                if (compatMode.stripReasoningContent && "reasoning_content" in nextMsg) {
                  nextMsg = { ...nextMsg };
                  delete nextMsg.reasoning_content;
                } else if (
                  shouldEnsureReasoningField &&
                  nextMsg.role === "assistant" &&
                  Array.isArray(nextMsg.tool_calls) &&
                  nextMsg.tool_calls.length > 0 &&
                  nextMsg.reasoning_content === undefined
                ) {
                  nextMsg = { ...nextMsg, reasoning_content: "" };
                }
                return nextMsg;
              });

              if (compatMode.stripOptionalParams) {
                delete patched.reasoning_effort;
                delete patched.enable_thinking;
                delete patched.thinking;
                delete patched.stream_options;
                delete patched.parallel_tool_calls;
                delete patched.response_format;
              } else {
                const fmt = body?.text?.format;
                if (fmt && typeof fmt === "object" && patched.response_format === undefined) {
                  if (fmt.type === "json_object") {
                    patched.response_format = { type: "json_object" };
                  } else if (fmt.type === "json_schema" && fmt.schema) {
                    patched.response_format = {
                      type: "json_schema",
                      json_schema: {
                        name: fmt.name || "response",
                        schema: fmt.schema,
                        ...(typeof fmt.strict === "boolean" ? { strict: fmt.strict } : {}),
                      },
                    };
                  }
                }
                if (
                  typeof body?.parallel_tool_calls === "boolean" &&
                  Array.isArray(patched.tools) &&
                  patched.tools.length > 0 &&
                  patched.parallel_tool_calls === undefined
                ) {
                  patched.parallel_tool_calls = body.parallel_tool_calls;
                }
              }
              return patched;
            },
          };

          let retryDelayMs = null;

          try {
            resetIdleTimer();
            const eventStream = this.models.streamSimple(model, piContext, streamOpts);
            for await (const ev of eventStream) {
              resetIdleTimer();
              if (signal?.aborted) break;

              if (ev.type === "start") {
                // Upstream confirmed HTTP 200. Delay flushing SSE headers briefly so if a relay
                // emits an immediate frame-1 error inside a 200 stream, we can still return an
                // exact HTTP 403/400/404 status. Slow reasoning models flush keepalives after 2.5s.
                if (stream && !headersSent && !postStartFlushTimer) {
                  postStartFlushTimer = setTimeout(() => {
                    if (!signal?.aborted && !attemptAbort.signal.aborted) {
                      ensureStreamStarted();
                      emitter.writeKeepalive();
                    }
                  }, POST_START_KEEPALIVE_DELAY_MS);
                }
              } else if (ev.type === "thinking_delta") {
                emittedVisibleOutput = true;
                ensureStreamStarted();
                emitter.pushReasoningDelta(ev.delta);
              } else if (ev.type === "thinking_end") {
                const block = ev.partial?.content?.[ev.contentIndex];
                if (block?.thinkingSignature) emitter.setReasoningSignature(block.thinkingSignature);
              } else if (ev.type === "text_delta") {
                emittedVisibleOutput = true;
                ensureStreamStarted();
                emitter.pushTextDelta(ev.delta);
              } else if (ev.type === "toolcall_start" || ev.type === "toolcall_delta") {
                const block = ev.partial?.content?.[ev.contentIndex];
                const name = block?.name || "";
                const route = name ? toolCatalog.wireToRoute.get(name) : null;
                if (route?.isGatewayWebTool) continue; // executed internally after turn
                // Custom tools (e.g. apply_patch) wrap raw patch text inside JSON {"input":"..."};
                // wait for toolcall_end so Codex receives clean unwrapped input without raw JSON deltas.
                if (route?.kind === "custom") continue;
                if (name) {
                  emittedVisibleOutput = true;
                  ensureStreamStarted();
                  let tracked = startedExternalTools.get(ev.contentIndex);
                  if (!tracked) {
                    tracked = {
                      key: `pi_${hop}_${ev.contentIndex}`,
                      callId: block?.id || `call_${hop}_${ev.contentIndex}`,
                      name,
                    };
                    startedExternalTools.set(ev.contentIndex, tracked);
                  } else if (block?.id && (!tracked.callId || /^call_\d+/.test(tracked.callId))) {
                    tracked.callId = block.id;
                  }
                  emitter.pushToolCallDelta({
                    key: tracked.key,
                    callId: tracked.callId,
                    name: tracked.name,
                    argsDelta: ev.type === "toolcall_delta" ? ev.delta : "",
                  });
                }
              } else if (ev.type === "toolcall_end") {
                const tc = ev.toolCall;
                if (tc?.thoughtSignature) emitter.setThoughtSignature(tc.thoughtSignature);
                const route = tc?.name ? toolCatalog.wireToRoute.get(tc.name) : null;
                if (route?.isGatewayWebTool) {
                  hopGatewayToolCalls.push(tc);
                } else if (tc) {
                  emittedVisibleOutput = true;
                  ensureStreamStarted();
                  const tracked = startedExternalTools.get(ev.contentIndex);
                  const key = tracked?.key || `pi_${hop}_${ev.contentIndex}`;
                  const callId = tc.id || tracked?.callId || `call_${hop}_${ev.contentIndex}`;
                  startedExternalTools.set(ev.contentIndex, { key, callId, name: tc.name });
                  emitter.finalizeToolCall({
                    key,
                    callId,
                    name: tc.name,
                    serializedArgs: JSON.stringify(tc.arguments ?? {}),
                  });
                }
              } else if (ev.type === "done") {
                finalMessage = ev.message;
                if (finalMessage?.usage) {
                  const u = finalMessage.usage;
                  emitter.addUsage(
                    (u.input || 0) + (u.cacheRead || 0) + (u.cacheWrite || 0),
                    u.output || 0,
                  );
                }
                for (const block of finalMessage?.content || []) {
                  if (block.type === "thinking" && block.thinkingSignature) {
                    emitter.setReasoningSignature(block.thinkingSignature);
                  }
                  if (block.type === "toolCall" && block.thoughtSignature) {
                    emitter.setThoughtSignature(block.thoughtSignature);
                  }
                }
              } else if (ev.type === "error") {
                clearPostStartTimer();
                const rawErr = ev.error?.errorMessage || ev.error || "Pi-AI upstream error";
                const rawMsg = typeof rawErr === "string" ? rawErr : rawErr?.message || String(rawErr);

                if (
                  !emittedVisibleOutput &&
                  !headersSent &&
                  !compatRecovered &&
                  !signal?.aborted &&
                  maybeEnableCompatRecovery(rawMsg, upstreamStatus)
                ) {
                  compatRecovered = true;
                  retryDelayMs = 100;
                  break;
                }

                const { err, classified } = buildClassifiedError(rawErr, upstreamStatus, upstreamHeaders);
                if (
                  classified.retryable &&
                  !emittedVisibleOutput &&
                  !headersSent &&
                  transientRetriesUsed < maxTransientRetries &&
                  !signal?.aborted
                ) {
                  transientRetriesUsed++;
                  retryDelayMs = classified.retryAfterMs ?? 700;
                  break;
                }

                if (!headersSent) {
                  throw err;
                }
                emitter.fail(classified.message, {
                  code: classified.codexCode,
                  type: classified.errorType,
                });
                return;
              }
            }

            if (idleTimedOut && !signal?.aborted) {
              const timeoutMsg = `Upstream stream idle timeout (${Math.round(STREAM_IDLE_TIMEOUT_MS / 1000)}s without data)`;
              const { err, classified } = buildClassifiedError(timeoutMsg, 504, null);
              if (!headersSent) throw err;
              emitter.fail(classified.message, {
                code: classified.codexCode,
                type: classified.errorType,
              });
              return;
            }
          } catch (streamErr) {
            clearPostStartTimer();
            if (signal?.aborted) return;
            if (streamErr?.classified) {
              throw streamErr;
            }
            const rawMsg = idleTimedOut
              ? `Upstream stream idle timeout (${Math.round(STREAM_IDLE_TIMEOUT_MS / 1000)}s without data)`
              : streamErr?.message || String(streamErr);

            if (
              !emittedVisibleOutput &&
              !headersSent &&
              !compatRecovered &&
              !idleTimedOut &&
              maybeEnableCompatRecovery(rawMsg, upstreamStatus)
            ) {
              compatRecovered = true;
              retryDelayMs = 100;
            } else {
              const { err, classified } = buildClassifiedError(
                idleTimedOut ? rawMsg : streamErr,
                idleTimedOut ? 504 : upstreamStatus,
                upstreamHeaders,
              );
              if (
                classified.retryable &&
                !emittedVisibleOutput &&
                !headersSent &&
                transientRetriesUsed < maxTransientRetries
              ) {
                transientRetriesUsed++;
                retryDelayMs = classified.retryAfterMs ?? 700;
              } else if (!headersSent) {
                throw err;
              } else {
                emitter.fail(classified.message, {
                  code: classified.codexCode,
                  type: classified.errorType,
                });
                return;
              }
            }
          } finally {
            if (idleTimer) clearTimeout(idleTimer);
            clearPostStartTimer();
            if (signal) signal.removeEventListener("abort", onOuterAbort);
          }

          if (retryDelayMs !== null) {
            await new Promise((r) => setTimeout(r, retryDelayMs));
            continue;
          }
          break;
        }

        if (signal?.aborted) return;

        if (hopGatewayToolCalls.length > 0 && startedExternalTools.size === 0 && hop < maxWebHops && finalMessage) {
          ensureStreamStarted();
          piContext.messages.push(finalMessage);
          for (const tc of hopGatewayToolCalls) {
            const args = tc.arguments || {};
            let resultText = "";
            let isToolError = false;
            try {
              if (tc.name === GATEWAY_WEB_SEARCH_TOOL) {
                const query = String(args.query || "").trim();
                const action = { type: "search", query, queries: query ? [query] : [] };
                const wsEntry = emitter.beginWebSearchCall(action);
                const rawRes = await webSearchExecutor(query, Number(args.max_results) || 6);
                resultText = typeof rawRes === "string" ? rawRes : JSON.stringify(rawRes);
                emitter.completeWebSearchCall(wsEntry, action);
              } else if (tc.name === GATEWAY_WEB_OPEN_TOOL) {
                const targetUrl = String(args.url || "").trim();
                const action = { type: "open_page", url: targetUrl };
                const wsEntry = emitter.beginWebSearchCall(action);
                const rawRes = await webOpenExecutor(targetUrl);
                resultText = typeof rawRes === "string" ? rawRes : JSON.stringify(rawRes);
                emitter.completeWebSearchCall(wsEntry, action);
              }
            } catch (toolErr) {
              isToolError = true;
              resultText = JSON.stringify({ error: toolErr?.message || String(toolErr) });
            }
            piContext.messages.push({
              role: "toolResult",
              toolCallId: tc.id,
              toolName: tc.name,
              content: [{ type: "text", text: resultText || "(empty)" }],
              isError: isToolError,
              timestamp: Date.now(),
            });
          }
          continue;
        }
        break;
      }

      if (signal?.aborted) return;

      if (stream) {
        ensureStreamStarted();
        emitter.finish();
      } else {
        const finalObj = emitter.buildFinalResponseObject();
        const payload = JSON.stringify(finalObj);
        res.writeHead(200, {
          "content-type": "application/json; charset=utf-8",
          "content-length": Buffer.byteLength(payload),
          "x-reasoning-included": "true",
        });
        res.end(payload);
      }
    } finally {
      clearPostStartTimer();
      if (keepaliveTimer) clearInterval(keepaliveTimer);
    }
  }
}
