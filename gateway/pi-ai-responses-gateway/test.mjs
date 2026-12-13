import assert from "node:assert/strict";
import { createGatewayServer, formatSseEvent, verifyBearerToken } from "./server.mjs";

async function runTests() {
  // 1. Constant-time bearer check
  assert.equal(verifyBearerToken("Bearer secret-123", "secret-123"), true);
  assert.equal(verifyBearerToken("Bearer secret-124", "secret-123"), false);
  assert.equal(verifyBearerToken("Basic abc", "secret-123"), false);
  assert.equal(verifyBearerToken(undefined, "secret-123"), false);

  // 2. Full OpenAI Responses SSE lifecycle streaming over loopback with auth
  const gw = createGatewayServer({
    token: "test-token-42",
    maxBodyBytes: 1024,
    streamHandler: async ({ body, res }) => {
      res.writeHead(200, {
        "content-type": "text/event-stream",
        "cache-control": "no-cache",
      });
      const responseId = "resp_test_1";
      const itemId = "msg_test_1";
      res.write(formatSseEvent("response.created", { response: { id: responseId, status: "in_progress" } }));
      res.write(formatSseEvent("response.output_item.added", {
        output_index: 0,
        item: { id: itemId, type: "message", role: "assistant", status: "in_progress", content: [] },
      }));
      res.write(formatSseEvent("response.content_part.added", {
        item_id: itemId,
        output_index: 0,
        content_index: 0,
        part: { type: "output_text", text: "" },
      }));
      res.write(formatSseEvent("response.output_text.delta", {
        item_id: itemId,
        output_index: 0,
        content_index: 0,
        delta: `echo:${body.model}`,
      }));
      res.write(formatSseEvent("response.output_text.done", {
        item_id: itemId,
        output_index: 0,
        content_index: 0,
        text: `echo:${body.model}`,
      }));
      res.write(formatSseEvent("response.output_item.done", {
        output_index: 0,
        item: { id: itemId, type: "message", role: "assistant", status: "completed", content: [{ type: "output_text", text: `echo:${body.model}` }] },
      }));
      res.write(formatSseEvent("response.completed", {
        response: { id: responseId, status: "completed" },
      }));
      res.end();
    },
  });

  const { host, port, token } = await gw.listen(0);
  const base = `http://${host}:${port}`;

  try {
    // Health endpoint works without auth
    const health = await fetch(`${base}/healthz`);
    assert.equal(health.status, 200);
    assert.deepEqual(await health.json(), { ok: true, routes: 0 });

    // Admin route rejects unauthenticated requests
    const unauth = await fetch(`${base}/admin/routes`, { method: "POST", body: "{}" });
    assert.equal(unauth.status, 401);

    // Register route
    const reg = await fetch(`${base}/admin/routes`, {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({ id: "anthropic", api: "anthropic-messages" }),
    });
    assert.equal(reg.status, 200);

    // Enforce maxBodyBytes (413)
    const tooBig = await fetch(`${base}/p/anthropic/v1/responses`, {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({ model: "claude", pad: "x".repeat(2048) }),
    });
    assert.equal(tooBig.status, 413);

    // Stream full Responses SSE event sequence
    const resp = await fetch(`${base}/p/anthropic/v1/responses`, {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({ model: "claude-sonnet-4-5" }),
    });
    assert.equal(resp.status, 200);
    const sse = await resp.text();
    for (const ev of [
      "event: response.created",
      "event: response.output_item.added",
      "event: response.content_part.added",
      "event: response.output_text.delta",
      "event: response.output_text.done",
      "event: response.output_item.done",
      "event: response.completed",
    ]) {
      assert.ok(sse.includes(ev), `missing SSE event ${ev}`);
    }
    assert.ok(sse.includes("echo:claude-sonnet-4-5"));
  } finally {
    await gw.close();
  }

  console.log("gateway/pi-ai-responses-gateway: OK (all contract tests passed)");
}

runTests().catch((err) => {
  console.error(err);
  process.exit(1);
});
