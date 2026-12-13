import assert from "node:assert/strict";
import http from "node:http";
import { createGatewayServer } from "./server.mjs";
import { buildAnthropicRequest, buildGeminiRequest, buildOpenAIChatRequest } from "./translator.mjs";

function startMockUpstream(handler) {
  return new Promise((resolve) => {
    const srv = http.createServer(async (req, res) => {
      const chunks = [];
      for await (const c of req) chunks.push(c);
      const body = chunks.length ? JSON.parse(Buffer.concat(chunks).toString("utf8")) : {};
      handler(req, res, body);
    });
    srv.listen(0, "127.0.0.1", () => {
      const { port } = srv.address();
      resolve({ url: `http://127.0.0.1:${port}`, close: () => new Promise((r) => srv.close(r)) });
    });
  });
}

async function runTests() {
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
    ],
  };

  const openaiChat = buildOpenAIChatRequest(sampleReq, { compat: { supportsDeveloperRole: true } });
  assert.equal(openaiChat.messages[0].role, "developer");
  assert.equal(openaiChat.messages[1].content[1].type, "image_url");
  assert.equal(openaiChat.tools[0].function.name, "read_file");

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
    assert.equal(req.url, "/v1/chat/completions");
    assert.equal(req.headers.authorization, "Bearer sk-deepseek-test");
    res.writeHead(200, { "content-type": "text/event-stream" });
    const frames = [
      { choices: [{ delta: { reasoning_content: "Checking repo..." } }] },
      { choices: [{ delta: { content: "Hello " } }] },
      { choices: [{ delta: { content: "Codex!" } }] },
      {
        choices: [
          {
            delta: {
              tool_calls: [{ index: 0, id: "call_1", function: { name: "read_file", arguments: "{\"path\":" } }],
            },
          },
        ],
      },
      {
        choices: [
          {
            delta: {
              tool_calls: [{ index: 0, function: { arguments: "\"README.md\"}" } }],
            },
          },
        ],
      },
      { choices: [], usage: { prompt_tokens: 120, completion_tokens: 45 } },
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

  const { host, port } = await gw.start();
  const base = `http://${host}:${port}`;

  try {
    // Health endpoint
    const health = await (await fetch(`${base}/healthz`)).json();
    assert.equal(health.ok, true);
    assert.equal(health.wireApi, "responses");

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

    console.log("gateway/pi-ai-responses-gateway: OK (OpenAI-Chat, Anthropic, Gemini true-streaming + multimodal + tools verified)");
  } finally {
    await gw.stop();
    await mockOpenAI.close();
    await mockAnthropic.close();
    await mockGemini.close();
  }
}

runTests().catch((err) => {
  console.error(err);
  process.exit(1);
});
