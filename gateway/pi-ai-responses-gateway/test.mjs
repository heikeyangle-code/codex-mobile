import assert from "node:assert/strict";
import { mkdtempSync, readFileSync, rmSync } from "node:fs";
import http from "node:http";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createGatewayServer, buildCodexCatalogModelInfo } from "./server.mjs";
import { classifyUpstreamError } from "./error-classifier.mjs";
import {
  ResponsesSseEmitter,
  buildAnthropicRequest,
  buildGeminiRequest,
  buildOpenAIChatRequest,
  buildToolCatalog,
  normalizeResponsesInput,
  sanitizeNormalizedTranscript,
} from "./translator.mjs";

const __dirname = dirname(fileURLToPath(import.meta.url));
const ASSETS_GATEWAY_DIR = resolve(__dirname, "../../app/src/main/assets/gateway");

function startMockUpstream(handler) {
  return new Promise((resolvePromise) => {
    const srv = http.createServer(async (req, res) => {
      const chunks = [];
      for await (const c of req) chunks.push(c);
      const body = chunks.length ? JSON.parse(Buffer.concat(chunks).toString("utf8")) : {};
      handler(req, res, body);
    });
    srv.listen(0, "127.0.0.1", () => {
      const { port } = srv.address();
      resolvePromise({ url: `http://127.0.0.1:${port}`, close: () => new Promise((r) => srv.close(r)) });
    });
  });
}

async function runTests() {
  // 0. Guard against stale Android asset copies
  for (const file of [
    "server.mjs",
    "translator.mjs",
    "pi-runtime.mjs",
    "error-classifier.mjs",
    "catalog-builder.mjs",
    "pi-ai.bundle.mjs",
    "package.json",
  ]) {
    const src = readFileSync(join(__dirname, file));
    const dst = readFileSync(join(ASSETS_GATEWAY_DIR, file));
    assert.ok(src.equals(dst), `Asset out of sync: app/src/main/assets/gateway/${file}`);
  }

  // 1. Verify multimodal + tool call translation across all 3 protocols
  const sampleReq = {
    model: "test-model",
    instructions: "You are Codex.",
    reasoning: { effort: "high" },
    input: [
      {
        role: "user",
        content: [
          { type: "input_text", text: "Inspect this screenshot" },
          { type: "input_image", image_url: "data:image/png;base64,AAAA" },
        ],
      },
    ],
    tools: [
      {
        type: "function",
        name: "read_file",
        description: "Read a file",
        parameters: { type: "object", properties: { path: { type: "string" } } },
      },
      {
        type: "custom",
        name: "apply_patch",
        description: "Apply a unified patch",
      },
      {
        type: "namespace",
        name: "mcp_git",
        tools: [{ type: "function", name: "status", description: "Git status" }],
      },
    ],
  };

  const openaiChat = buildOpenAIChatRequest(sampleReq, { compat: { supportsDeveloperRole: true } });
  assert.equal(openaiChat.messages[0].role, "developer");
  assert.equal(openaiChat.messages[1].content[1].type, "image_url");
  assert.equal(openaiChat.tools[0].function.name, "read_file");
  assert.equal(openaiChat.tools[1].function.name, "apply_patch");
  assert.equal(openaiChat.tools[2].function.name, "mcp_git__status");

  const anthropic = buildAnthropicRequest(sampleReq);
  assert.equal(anthropic.system, "You are Codex.");
  assert.equal(anthropic.messages[0].content[1].source.type, "base64");
  assert.equal(anthropic.thinking.type, "enabled");
  assert.equal(anthropic.tools[0].name, "read_file");

  const gemini = buildGeminiRequest(sampleReq);
  assert.equal(gemini.contents[0].parts[1].inlineData.mimeType, "image/png");
  assert.equal(gemini.tools[0].functionDeclarations[0].name, "read_file");

  // 2. End-to-end true SSE streaming test: OpenAI Chat Completions (reasoning + text + tool call)
  const mockOpenAI = await startMockUpstream((req, res) => {
    if (req.method === "GET" && req.url === "/models") {
      res.writeHead(404, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: "not found" }));
      return;
    }
    if (req.method === "GET" && req.url === "/v1/models") {
      res.writeHead(200, { "content-type": "application/json" });
      res.end(JSON.stringify({ data: [{ id: "deepseek-reasoner" }, { id: "claude-sonnet-4-6" }] }));
      return;
    }
    assert.equal(req.url, "/v1/chat/completions");
    assert.equal(req.headers.authorization, "Bearer sk-deepseek-test");
    res.writeHead(200, { "content-type": "text/event-stream" });
    const frames = [
      { id: "chatcmpl-1", object: "chat.completion.chunk", created: 1, model: "deepseek-reasoner", choices: [{ index: 0, delta: { reasoning_content: "Checking repo..." }, finish_reason: null }] },
      { id: "chatcmpl-1", object: "chat.completion.chunk", created: 1, model: "deepseek-reasoner", choices: [{ index: 0, delta: { content: "Hello " }, finish_reason: null }] },
      { id: "chatcmpl-1", object: "chat.completion.chunk", created: 1, model: "deepseek-reasoner", choices: [{ index: 0, delta: { content: "Codex!" }, finish_reason: null }] },
      {
        id: "chatcmpl-1",
        object: "chat.completion.chunk",
        created: 1,
        model: "deepseek-reasoner",
        choices: [
          {
            index: 0,
            delta: {
              tool_calls: [{ index: 0, id: "call_1", type: "function", function: { name: "read_file", arguments: "{\"path\":" } }],
            },
            finish_reason: null,
          },
        ],
      },
      {
        id: "chatcmpl-1",
        object: "chat.completion.chunk",
        created: 1,
        model: "deepseek-reasoner",
        choices: [
          {
            index: 0,
            delta: {
              tool_calls: [{ index: 0, function: { arguments: "\"README.md\"}" } }],
            },
            finish_reason: "tool_calls",
          },
        ],
      },
      { id: "chatcmpl-1", object: "chat.completion.chunk", created: 1, model: "deepseek-reasoner", choices: [], usage: { prompt_tokens: 120, completion_tokens: 45, total_tokens: 165 } },
    ];
    for (const f of frames) res.write(`data: ${JSON.stringify(f)}\n\n`);
    res.write("data: [DONE]\n\n");
    res.end();
  });

  // 3. End-to-end true SSE streaming test: Anthropic Messages (thinking + text + tool_use)
  const mockAnthropic = await startMockUpstream((req, res) => {
    assert.equal(req.url, "/v1/messages");
    assert.equal(req.headers["x-api-key"], "sk-ant-test");
    res.writeHead(200, { "content-type": "text/event-stream" });
    const events = [
      ["message_start", { type: "message_start", message: { usage: { input_tokens: 80 } } }],
      ["content_block_delta", { type: "content_block_delta", index: 0, delta: { type: "thinking_delta", thinking: "Step 1" } }],
      ["content_block_delta", { type: "content_block_delta", index: 1, delta: { type: "text_delta", text: "Done!" } }],
      ["content_block_start", { type: "content_block_start", index: 2, content_block: { type: "tool_use", id: "tu_1", name: "shell" } }],
      ["content_block_delta", { type: "content_block_delta", index: 2, delta: { type: "input_json_delta", partial_json: "{\"cmd\":\"ls\"}" } }],
      ["message_delta", { type: "message_delta", usage: { output_tokens: 30 } }],
    ];
    for (const [ev, data] of events) res.write(`event: ${ev}\ndata: ${JSON.stringify(data)}\n\n`);
    res.end();
  });

  // 4. End-to-end true SSE streaming test: Google Gemini
  const mockGemini = await startMockUpstream((req, res) => {
    assert.ok(req.url.includes("gemini-2.5-pro:streamGenerateContent"));
    assert.equal(req.headers["x-goog-api-key"], "gem-key");
    res.writeHead(200, { "content-type": "text/event-stream" });
    res.write(
      `data: ${JSON.stringify({
        candidates: [{ content: { parts: [{ thought: true, text: "Thinking..." }, { text: "Gemini OK" }] } }],
        usageMetadata: { promptTokenCount: 50, candidatesTokenCount: 15 },
      })}\n\n`,
    );
    res.end();
  });

  // Part A: Direct translator legacy contract tests
  const gw = createGatewayServer({
    port: 0,
    bearerToken: "gw-secret-token",
    providers: {
      deepseek: {
        api: "openai-completions",
        baseUrl: `${mockOpenAI.url}/v1`,
        apiKey: "sk-deepseek-test",
        models: [{ id: "deepseek-reasoner" }],
      },
      claude: {
        api: "anthropic-messages",
        baseUrl: mockAnthropic.url,
        apiKey: "sk-ant-test",
        models: [{ id: "claude-sonnet-4-5" }],
      },
      gemini: {
        api: "google-generative-ai",
        baseUrl: mockGemini.url,
        apiKey: "gem-key",
        models: [{ id: "gemini-2.5-pro" }],
      },
    },
  });

  // Part B: Real `@earendil-works/pi-ai@1.10.0` persistent runtime tests
  const tempDataDir = mkdtempSync(join(tmpdir(), "codex-piai-gw-"));
  const piGw = createGatewayServer({
    port: 0,
    dataDir: tempDataDir,
    bearerToken: "pi-gw-token",
  });

  const { host, port } = await gw.start();
  const base = `http://${host}:${port}`;
  const piAddr = await piGw.start();
  const piBase = `http://${piAddr.host}:${piAddr.port}`;

  try {
    // Health endpoint
    const health = await (await fetch(`${base}/healthz`)).json();
    assert.equal(health.ok, true);
    assert.equal(health.wireApi, "responses");
    assert.equal(health.piAiEngine, true);
    assert.ok(health.providerCount >= 40, `Expected >=40 built-in Pi-AI providers, got ${health.providerCount}`);
    assert.ok(health.modelCount >= 1000, `Expected >=1000 built-in Pi-AI models, got ${health.modelCount}`);

    // Auth enforcement
    const unauth = await fetch(`${base}/p/deepseek/v1/responses`, { method: "POST", body: "{}" });
    assert.equal(unauth.status, 401);

    const authHeaders = {
      "content-type": "application/json",
      authorization: "Bearer gw-secret-token",
    };

    // DeepSeek OpenAI-Chat SSE -> Responses SSE
    const dsResp = await fetch(`${base}/p/deepseek/v1/responses`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ model: "deepseek-reasoner", stream: true, input: "hi" }),
    });
    assert.equal(dsResp.status, 200);
    const dsSse = await dsResp.text();
    assert.ok(dsSse.includes("event: response.reasoning_summary_text.delta"));
    assert.ok(dsSse.includes("Checking repo..."));
    assert.ok(dsSse.includes("event: response.output_text.delta"));
    assert.ok(dsSse.includes("Hello "));
    assert.ok(dsSse.includes("event: response.function_call_arguments.done"));
    assert.ok(dsSse.includes("README.md"));
    assert.ok(dsSse.includes("event: response.completed"));

    // Anthropic Messages SSE -> Responses SSE
    const anthResp = await fetch(`${base}/p/claude/v1/responses`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ model: "claude-sonnet-4-5", stream: true, input: "hi" }),
    });
    assert.equal(anthResp.status, 200);
    const anthSse = await anthResp.text();
    assert.ok(anthSse.includes("Step 1"));
    assert.ok(anthSse.includes("Done!"));
    assert.ok(anthSse.includes("tu_1"));
    assert.ok(anthSse.includes("event: response.completed"));

    // Gemini SSE -> Responses SSE
    const gemResp = await fetch(`${base}/p/gemini/v1/responses`, {
      method: "POST",
      headers: authHeaders,
      body: JSON.stringify({ model: "gemini-2.5-pro", stream: true, input: "hi" }),
    });
    assert.equal(gemResp.status, 200);
    const gemSse = await gemResp.text();
    assert.ok(gemSse.includes("Thinking..."));
    assert.ok(gemSse.includes("Gemini OK"));
    assert.ok(gemSse.includes("event: response.completed"));

    // Real Pi-AI Runtime Management APIs (`/_gw/*`) + real `streamSimple` execution
    const piHeaders = {
      "content-type": "application/json",
      authorization: "Bearer pi-gw-token",
    };

    const catalog = await (await fetch(`${piBase}/_gw/catalog`, { headers: piHeaders })).json();
    assert.ok(catalog.providers.length >= 43, "All 43+ official Pi-AI providers present");
    assert.ok(catalog.models.length >= 1600, "All 1,600+ official Pi-AI models present");
    const anthropicProv = catalog.providers.find((p) => p.id === "anthropic");
    assert.ok(anthropicProv?.offersSubscription, "Anthropic exposes OAuth subscription");
    const copilotProv = catalog.providers.find((p) => p.id === "github-copilot");
    assert.ok(copilotProv?.offersSubscription, "GitHub Copilot exposes OAuth subscription");
    const openrouterProv = catalog.providers.find((p) => p.id === "openrouter");
    assert.ok(openrouterProv?.offersWebLogin, "OpenRouter exposes OAuth web login");

    // Save API key into auth.json & verify configured state
    const setKeyRes = await fetch(`${piBase}/_gw/auth/api-key`, {
      method: "POST",
      headers: piHeaders,
      body: JSON.stringify({ providerId: "deepseek", apiKey: "sk-deepseek-test" }),
    });
    assert.equal(setKeyRes.status, 200);

    // Override deepseek baseUrl to mockOpenAI via transactional models.json PUT
    const putProvRes = await fetch(`${piBase}/_gw/models-config/provider/deepseek`, {
      method: "PUT",
      headers: piHeaders,
      body: JSON.stringify({
        entry: {
          baseUrl: `${mockOpenAI.url}/v1`,
          api: "openai-completions",
          models: [{ id: "deepseek-reasoner", name: "DeepSeek Reasoner", reasoning: true }],
        },
      }),
    });
    assert.equal(putProvRes.status, 200);

    // Execute REAL `@earendil-works/pi-ai` `streamSimple` through `/p/deepseek/v1/responses`!
    const piStreamResp = await fetch(`${piBase}/p/deepseek/v1/responses`, {
      method: "POST",
      headers: piHeaders,
      body: JSON.stringify({
        model: "deepseek-reasoner",
        stream: true,
        reasoning: { effort: "high" },
        input: "Check README",
        tools: [
          {
            type: "function",
            name: "read_file",
            description: "Read a file",
            parameters: { type: "object", properties: { path: { type: "string" } } },
          },
        ],
      }),
    });
    assert.equal(piStreamResp.status, 200);
    const piStreamSse = await piStreamResp.text();
    assert.ok(piStreamSse.includes("Checking repo..."), "Real Pi-AI streamed reasoning delta");
    assert.ok(piStreamSse.includes("Hello "), "Real Pi-AI streamed text delta");
    assert.ok(piStreamSse.includes("README.md"), "Real Pi-AI streamed tool call");
    assert.ok(piStreamSse.includes("event: response.completed"), "Real Pi-AI completed cleanly");

    // Probe & matchCatalog tests
    const probeResp = await (
      await fetch(`${piBase}/_gw/probe`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({
          providerId: "deepseek",
          baseUrl: `${mockOpenAI.url}/v1`,
          api: "openai-completions",
        }),
      })
    ).json();
    assert.equal(probeResp.models.length, 2);
    assert.equal(probeResp.models[1].matchedCatalog, true, "Probed claude-sonnet-4-6 enriched from Pi-AI catalog");

    // Probe fallback without /v1 suffix must automatically try /v1/models
    const probeFallbackResp = await (
      await fetch(`${piBase}/_gw/probe`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({
          providerId: "deepseek",
          baseUrl: `${mockOpenAI.url}`,
          api: "openai-completions",
        }),
      })
    ).json();
    assert.equal(probeFallbackResp.models.length, 2);
    assert.ok(probeFallbackResp.url.endsWith("/v1/models"), "Fallback probe resolved /v1/models");

    const matchResp = await (
      await fetch(`${piBase}/_gw/match-catalog`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({
          providerId: "",
          modelIds: [
            "claude-sonnet-4-6",
            "claude-sonnet-4.5",
            "deepseek-chat",
            "openai/gpt-4o",
            "models/gemini-2.5-pro",
            "claude-sonnet-4",
            "gpt-4",
            "qwen3-coder-plus",
          ],
        }),
      })
    ).json();
    assert.equal(matchResp.matched["claude-sonnet-4-6"].reasoning, true);
    assert.ok(matchResp.matched["claude-sonnet-4.5"], "Dot/dash version normalization matches claude-sonnet-4.5");
    assert.equal(matchResp.matched["deepseek-chat"].name, "DeepSeek V3", "No aggregator vendor colon prefix leak");
    assert.equal(matchResp.matched["openai/gpt-4o"].name, "GPT-4o", "No OpenAI: prefix leak");
    assert.equal(matchResp.matched["models/gemini-2.5-pro"].name, "Gemini 2.5 Pro", "models/ prefix stripped cleanly");
    assert.equal(matchResp.matched["claude-sonnet-4"], undefined, "No false Tier-4 cross-match for claude-sonnet-4");
    assert.equal(matchResp.matched["gpt-4"], undefined, "No false Tier-4 cross-match for gpt-4");
    assert.equal(matchResp.matched["qwen3-coder-plus"], undefined, "No false Tier-4 cross-match for qwen3-coder-plus");

    // Prefs persistence (scopedModels, modelThinkingLevels, cacheRetention)
    const prefsOut = await (
      await fetch(`${piBase}/_gw/prefs`, {
        method: "PUT",
        headers: piHeaders,
        body: JSON.stringify({
          scopedModels: ["anthropic/claude-sonnet-4-6", "deepseek/deepseek-reasoner"],
          modelThinkingLevels: { "deepseek/deepseek-reasoner": "high" },
          cacheRetention: "long",
        }),
      })
    ).json();
    assert.deepEqual(prefsOut.scopedModels, ["anthropic/claude-sonnet-4-6", "deepseek/deepseek-reasoner"]);
    assert.equal(prefsOut.cacheRetention, "long");

    // Logout removes auth.json credential
    const logoutRes = await fetch(`${piBase}/_gw/auth/deepseek`, { method: "DELETE", headers: piHeaders });
    assert.equal(logoutRes.status, 200);

    // 5. Verify error classifier exact zero-retry mapping (402 billing, 502-wrapped 11128, context, 404, policy)
    const c402 = classifyUpstreamError('402: {"error":{"message":"Insufficient Balance"}}', { status: 402 });
    assert.equal(c402.retryable, false);
    assert.equal(c402.httpStatus, 403);
    assert.equal(c402.codexCode, "inference_hook_denied");
    assert.ok(c402.message.includes("Insufficient Balance"));

    const c502Auth = classifyUpstreamError(
      '502: {"message":"{\\"code\\":11128,\\"msg\\":\\"Illegal API invocation from region US\\"}"}',
      { status: 502 },
    );
    assert.equal(c502Auth.retryable, false);
    assert.equal(c502Auth.httpStatus, 403);
    assert.equal(c502Auth.codexCode, "inference_hook_denied");
    assert.ok(c502Auth.message.includes("Illegal API invocation"));

    const cCtx = classifyUpstreamError("This model's maximum context length is 128000 tokens", { status: 400 });
    assert.equal(cCtx.retryable, false);
    assert.equal(cCtx.httpStatus, 400);
    assert.equal(cCtx.codexCode, "context_length_exceeded");

    const c404 = classifyUpstreamError("model 'foo-bar' not found", { status: 404 });
    assert.equal(c404.retryable, false);
    assert.equal(c404.httpStatus, 404);
    assert.equal(c404.codexCode, "model_not_found");

    const cPolicy = classifyUpstreamError("Request blocked by content policy violation", { status: 400 });
    assert.equal(cPolicy.retryable, false);
    assert.equal(cPolicy.httpStatus, 400);
    assert.equal(cPolicy.codexCode, "content_policy_violation");

    // 6. Real Pi-AI end-to-end ZERO-RETRY verification on 402 Insufficient Balance & 502-wrapped 11128
    let errorMode = "402";
    let errorUpstreamHits = 0;
    let capturedToolPayload = null;
    const mockErrorAndTools = await startMockUpstream((req, res, body) => {
      if (req.url === "/v1/chat/completions") {
        if (errorMode === "402") {
          errorUpstreamHits++;
          res.writeHead(402, { "content-type": "application/json" });
          res.end(JSON.stringify({ error: { message: "Insufficient Balance: please top up" } }));
          return;
        }
        if (errorMode === "502_11128") {
          errorUpstreamHits++;
          res.writeHead(502, { "content-type": "application/json" });
          res.end(
            JSON.stringify({
              message: JSON.stringify({ code: 11128, msg: "Illegal API invocation from unsupported region" }),
            }),
          );
          return;
        }
        if (errorMode === "tools_ok") {
          capturedToolPayload = body;
          res.writeHead(200, { "content-type": "text/event-stream" });
          res.write(
            `data: ${JSON.stringify({
              id: "chatcmpl-t",
              object: "chat.completion.chunk",
              created: 1,
              model: "deepseek-reasoner",
              choices: [{ index: 0, delta: { content: "Tools transcript valid!" }, finish_reason: "stop" }],
            })}\n\n`,
          );
          res.write("data: [DONE]\n\n");
          res.end();
          return;
        }
      }
      res.writeHead(404);
      res.end();
    });

    try {
      await fetch(`${piBase}/_gw/auth/api-key`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({ providerId: "deepseek", apiKey: "sk-deepseek-test" }),
      });
      await fetch(`${piBase}/_gw/models-config/provider/deepseek`, {
        method: "PUT",
        headers: piHeaders,
        body: JSON.stringify({
          entry: {
            baseUrl: `${mockErrorAndTools.url}/v1`,
            api: "openai-completions",
            models: [{ id: "deepseek-reasoner", name: "DeepSeek Reasoner", reasoning: true }],
          },
        }),
      });

      // 402 Insufficient Balance must hit upstream EXACTLY ONCE (0 retries!) and return 403 inference_hook_denied
      errorMode = "402";
      errorUpstreamHits = 0;
      const r402 = await fetch(`${piBase}/p/deepseek/v1/responses`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({ model: "deepseek-reasoner", stream: true, input: "hi" }),
      });
      assert.equal(r402.status, 403, "402 billing maps to zero-retry HTTP 403");
      assert.equal(errorUpstreamHits, 1, "402 billing must NEVER retry upstream");
      const j402 = await r402.json();
      assert.equal(j402.error.code, "inference_hook_denied");
      assert.ok(j402.error.message.includes("Insufficient Balance"));

      // 502 wrapping {"code":11128,"msg":"Illegal API invocation..."} must hit upstream ONCE (0 retries!)
      errorMode = "502_11128";
      errorUpstreamHits = 0;
      const r502 = await fetch(`${piBase}/p/deepseek/v1/responses`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify({ model: "deepseek-reasoner", stream: true, input: "hi" }),
      });
      assert.equal(r502.status, 403, "502-wrapped 11128 auth denial maps to zero-retry HTTP 403");
      assert.equal(errorUpstreamHits, 1, "502-wrapped 11128 auth denial must NEVER retry upstream");
      const j502 = await r502.json();
      assert.equal(j502.error.code, "inference_hook_denied");
      assert.ok(j502.error.message.includes("Illegal API invocation"));

      // 7. Stress-test tool transcript sanitization (orphaned tool output + interleaved user + parallel tools + image + missing tool result)
      const messyToolReq = {
        model: "deepseek-reasoner",
        stream: true,
        instructions: "You are Codex.",
        input: [
          { type: "function_call_output", call_id: "orphan_call_0", output: "stale compacted output" },
          { role: "user", content: [{ type: "input_text", text: "Fix build" }] },
          { type: "function_call", call_id: "c1", name: "read_file", arguments: "{\"path\":\"a.kt\"}" },
          { type: "custom_tool_call", call_id: "c2", name: "apply_patch", input: "*** Begin Patch\n*** End Patch" },
          { type: "function_call", call_id: "c3", name: "read_file", arguments: "{\"path\":\"b.kt\"}" },
          // Interleaved user note BEFORE tool outputs arrive (breaks strict OpenAI APIs without sanitizer!)
          { role: "user", content: [{ type: "input_text", text: "Also check tests" }] },
          {
            type: "function_call_output",
            call_id: "c1",
            output: [
              { type: "input_text", text: "file a contents" },
              { type: "input_image", image_url: "data:image/png;base64,AAAA" },
            ],
          },
          { type: "custom_tool_call_output", call_id: "c2", output: "patched ok" },
          // Note: c3 has NO tool output at all -> sanitizer must synthesize one!
        ],
        tools: [
          {
            type: "function",
            name: "read_file",
            description: "Read file",
            parameters: { type: "object", properties: { path: { type: "string" } } },
          },
          { type: "custom", name: "apply_patch", description: "Apply patch" },
        ],
      };

      // Verify direct buildOpenAIChatRequest invariants
      const directChat = buildOpenAIChatRequest(messyToolReq, { modelReasoning: true });
      const assertStrictOpenAiToolOrdering = (msgs, label) => {
        let pendingCalls = new Set();
        for (const msg of msgs) {
          if (msg.role === "assistant" && Array.isArray(msg.tool_calls) && msg.tool_calls.length > 0) {
            assert.equal(pendingCalls.size, 0, `${label}: new assistant tool_calls before previous calls resolved`);
            pendingCalls = new Set(msg.tool_calls.map((tc) => tc.id));
            assert.ok("reasoning_content" in msg, `${label}: thinking model assistant tool_calls must include reasoning_content`);
          } else if (msg.role === "tool") {
            assert.ok(pendingCalls.has(msg.tool_call_id), `${label}: role='tool' (${msg.tool_call_id}) without preceding matching tool_calls`);
            pendingCalls.delete(msg.tool_call_id);
          } else {
            assert.equal(pendingCalls.size, 0, `${label}: ${msg.role} message interleaved while tool_calls still pending: ${[...pendingCalls]}`);
          }
        }
        assert.equal(pendingCalls.size, 0, `${label}: unmatched tool_calls at end of messages`);
      };
      assertStrictOpenAiToolOrdering(directChat.messages, "buildOpenAIChatRequest");

      // Verify real Pi-AI `streamSimple` sends strictly valid tool ordering to upstream!
      errorMode = "tools_ok";
      capturedToolPayload = null;
      const rTools = await fetch(`${piBase}/p/deepseek/v1/responses`, {
        method: "POST",
        headers: piHeaders,
        body: JSON.stringify(messyToolReq),
      });
      assert.equal(rTools.status, 200);
      const toolsSse = await rTools.text();
      assert.ok(toolsSse.includes("Tools transcript valid!"));
      assert.ok(capturedToolPayload && Array.isArray(capturedToolPayload.messages));
      assertStrictOpenAiToolOrdering(capturedToolPayload.messages, "Pi-AI streamSimple");

      // Verify GET /p/deepseek/v1/models returns valid upstream Codex ModelsResponse
      const modelsResp = await (await fetch(`${piBase}/p/deepseek/v1/models`, { headers: piHeaders })).json();
      assert.equal(modelsResp.object, "list");
      assert.ok(Array.isArray(modelsResp.models) && modelsResp.models.length > 0);
      const dsModel = modelsResp.models.find((m) => m.slug === "deepseek-reasoner");
      assert.ok(dsModel, "deepseek-reasoner present in /p/deepseek/v1/models");
      assert.ok(typeof dsModel.base_instructions === "string" && dsModel.base_instructions.length > 20);
      assert.ok(typeof dsModel.model_messages?.instructions_template === "string");
    } finally {
      await mockErrorAndTools.close();
    }

    // Verify full Codex ModelInfo catalog unlock for third-party Channel B models
    const codexInfo = buildCodexCatalogModelInfo(
      {
        id: "deepseek-reasoner",
        name: "DeepSeek Reasoner",
        provider: "deepseek",
        reasoning: true,
        input: ["text", "image"],
        contextWindow: 128000,
      },
      1,
    );
    assert.equal(codexInfo.slug, "deepseek-reasoner");
    assert.ok(typeof codexInfo.base_instructions === "string" && codexInfo.base_instructions.length > 20);
    assert.ok(typeof codexInfo.model_messages?.instructions_template === "string");
    assert.equal(codexInfo.shell_type, "unified_exec");
    assert.equal(codexInfo.apply_patch_tool_type, "freeform");
    assert.equal(codexInfo.web_search_tool_type, "text_and_image");
    assert.equal(codexInfo.multi_agent_version, "v2");
    assert.equal(codexInfo.multi_agent_reasoning_effort, "high");
    assert.equal(codexInfo.tool_mode, null);
    assert.equal(codexInfo.supports_parallel_tool_calls, true);
    assert.equal(codexInfo.supports_reasoning_summaries, true);
    assert.equal(codexInfo.supports_reasoning_effort_updates, true);
    assert.equal(codexInfo.include_skills_usage_instructions, true);
    assert.equal(codexInfo.include_plugin_usage_instructions, true);
    assert.equal(codexInfo.include_apps_usage_instructions, true);
    assert.equal(codexInfo.support_verbosity, true);
    assert.equal(codexInfo.context_window, 128000);
    assert.deepEqual(codexInfo.input_modalities, ["text", "image"]);
    assert.equal(codexInfo.supported_reasoning_levels.length, 6);
    assert.ok(codexInfo.experimental_supported_tools.includes("clock"));
    assert.ok(codexInfo.experimental_supported_tools.includes("send_message_to_user_async"));

    const textOnlyInfo = buildCodexCatalogModelInfo(
      { id: "deepseek-chat", name: "DeepSeek Chat", provider: "deepseek", reasoning: false, input: ["text"] },
      2,
    );
    assert.equal(textOnlyInfo.web_search_tool_type, "text");
    assert.equal(textOnlyInfo.supports_image_detail_original, false);

    // Quick direct sanity check for sanitizeNormalizedTranscript export
    assert.equal(typeof sanitizeNormalizedTranscript, "function");

    // 7. Code Mode (exec + wait) & tool_search translation + custom_tool_call_input.delta + unwrap
    const codeModeCatalog = buildToolCatalog({
      tools: [
        { type: "custom", name: "exec", description: "Run JS in V8 Code Mode", format: { type: "grammar", syntax: "text" } },
        { type: "function", name: "wait", description: "Wait on yielded Code Mode cell", parameters: { type: "object", properties: { cell_id: { type: "string" } } } },
        { type: "tool_search", execution: "client" },
      ],
    });
    assert.equal(codeModeCatalog.wireToRoute.get("exec")?.kind, "custom");
    assert.equal(codeModeCatalog.wireToRoute.get("wait")?.kind, "function");
    assert.equal(codeModeCatalog.wireToRoute.get("tool_search")?.kind, "function");

    // tool_search_call + tool_search_output survive normalization as paired tool turns
    const tsMessages = normalizeResponsesInput({
      input: [
        { role: "user", content: "find tools" },
        { type: "tool_search_call", call_id: "ts_1", arguments: { query: "calendar" } },
        { type: "tool_search_output", call_id: "ts_1", tools: [{ name: "calendar_list" }] },
      ],
    });
    assert.ok(tsMessages.some((m) => m.role === "assistant_tool_call" && m.name === "tool_search"));
    assert.ok(tsMessages.some((m) => m.role === "tool" && m.callId === "ts_1" && m.output.includes("calendar_list")));

    // ResponsesSseEmitter unwraps { code: "```js\n...\n```" } for Code Mode exec AND emits delta + done
    const sseChunks = [];
    const fakeRes = {
      writeHead() {},
      write(chunk) { sseChunks.push(String(chunk)); },
      end() {},
    };
    const cmEmitter = new ResponsesSseEmitter(fakeRes, {
      responseId: "resp_cm_1",
      model: "claude-sonnet-4-6",
      toolCatalog: codeModeCatalog,
    });
    cmEmitter.pushToolCallDelta({
      key: "0",
      callId: "call_cm_1",
      name: "exec",
      argsDelta: JSON.stringify({ code: "```js\nconst x = 40 + 2;\nconsole.log(x);\n```" }),
    });
    cmEmitter.finish();
    const sseText = sseChunks.join("");
    assert.ok(sseText.includes("event: response.custom_tool_call_input.delta"), "Missing custom_tool_call_input.delta");
    assert.ok(sseText.includes("event: response.custom_tool_call_input.done"), "Missing custom_tool_call_input.done");
    assert.ok(sseText.includes("const x = 40 + 2;"), "Code Mode JS not unwrapped cleanly");
    assert.ok(!sseText.includes("```js"), "Markdown fence was not stripped from Code Mode exec input");

    console.log(
      `gateway/pi-ai-responses-gateway: OK (Pi-AI v1.10.0: ${catalog.providers.length} providers, ${catalog.models.length} models, Code Mode + tool_search + zero-retry 402/502-auth + strict tool-ordering + unlocked Codex catalog + assets synced)`,
    );
  } finally {
    await gw.stop();
    await piGw.stop();
    await mockOpenAI.close();
    await mockAnthropic.close();
    await mockGemini.close();
    rmSync(tempDataDir, { recursive: true, force: true });
  }
}

runTests().catch((err) => {
  console.error(err);
  process.exit(1);
});

