package app.codex.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

class CodexProtocolContractTest {

    @Test
    fun wireCodecOmitsJsonRpcVersionField() {
        val req = RpcMessage.Request(
            id = RequestId.Number(7L),
            method = CodexMethods.INITIALIZE,
            params = buildJsonObject { put("test", true) },
        )
        val encoded = CodexWireCodec.encode(req)
        assertFalse("Codex wire framing must omit jsonrpc header: $encoded", encoded.contains("\"jsonrpc\""))
        val decoded = CodexWireCodec.decode(encoded)
        assertEquals(req, decoded)
    }

    @Test
    fun wireCodecPreservesStringAndNumberRequestIdsAndEmittedAtMs() {
        val strResp = RpcMessage.Response(
            id = RequestId.Str("srv-req-42"),
            result = buildJsonObject { put("decision", "accept") },
        )
        assertEquals(strResp, CodexWireCodec.decode(CodexWireCodec.encode(strResp)))

        val notifRaw = """{"method":"item/agentMessage/delta","params":{"itemId":"m1","delta":"hi"},"emittedAtMs":1765600000123}"""
        val decoded = CodexWireCodec.decode(notifRaw) as RpcMessage.Notification
        assertEquals(CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA, decoded.method)
        assertEquals(1765600000123L, decoded.emittedAtMs)
    }

    @Test
    fun wireCodecRecognizesOverloadedErrorCode() {
        val errRaw = """{"id":9,"error":{"code":-32001,"message":"server overloaded"}}"""
        val decoded = CodexWireCodec.decode(errRaw) as RpcMessage.Error
        assertEquals(RequestId.Number(9L), decoded.id)
        assertTrue(decoded.error.isOverloaded)
    }

    @Test
    fun externalSandboxAndLoginAccountParamsMatchUpstreamSchema() {
        val policy: SandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled)
        val policyJson = CodexWireCodec.json.encodeToString(SandboxPolicy.serializer(), policy)
        assertEquals("""{"type":"externalSandbox","networkAccess":"enabled"}""", policyJson)
        assertEquals(policy, CodexWireCodec.json.decodeFromString(SandboxPolicy.serializer(), policyJson))

        val apiKey: LoginAccountParams = LoginAccountParams.ApiKey("sk-test")
        assertEquals(
            """{"type":"apiKey","apiKey":"sk-test"}""",
            CodexWireCodec.json.encodeToString(LoginAccountParams.serializer(), apiKey),
        )

        val deviceCode: LoginAccountParams = LoginAccountParams.ChatgptDeviceCode
        assertEquals(
            """{"type":"chatgptDeviceCode"}""",
            CodexWireCodec.json.encodeToString(LoginAccountParams.serializer(), deviceCode),
        )
    }

    @Test
    fun all19ThreadItemPayloadTypesAnd8V2ServerRequestsAreMapped() {
        val expectedItems = listOf(
            "userMessage", "hookPrompt", "agentMessage", "functionCallOutput",
            "plan", "reasoning", "commandExecution", "fileChange", "mcpToolCall",
            "dynamicToolCall", "collabAgentToolCall", "subAgentActivity",
            "webSearch", "imageView", "sleep", "imageGeneration",
            "enteredReviewMode", "exitedReviewMode", "contextCompaction",
        )
        assertEquals(19, expectedItems.size)
        for (wire in expectedItems) {
            val mapped = ThreadItemType.fromWire(wire)
            assertTrue("Missing mapping for $wire", mapped != ThreadItemType.Unknown)
            assertEquals(wire, mapped.wireType)
        }

        val v2ServerMethods = listOf(
            CodexMethods.REQ_COMMAND_EXECUTION_APPROVAL,
            CodexMethods.REQ_FILE_CHANGE_APPROVAL,
            CodexMethods.REQ_TOOL_USER_INPUT,
            CodexMethods.REQ_MCP_ELICITATION,
            CodexMethods.REQ_PERMISSIONS_APPROVAL,
            CodexMethods.REQ_DYNAMIC_TOOL_CALL,
            CodexMethods.REQ_CHATGPT_AUTH_TOKENS_REFRESH,
            CodexMethods.REQ_ATTESTATION_GENERATE,
        )
        assertEquals(8, v2ServerMethods.size)
        for (method in v2ServerMethods) {
            assertTrue(ServerRequestKind.fromMethod(method) != ServerRequestKind.Unknown)
        }
    }

    @Test
    fun stateReducerAppliesStreamingDeltasWithoutThrottleAndResolvesServerRequests() {
        var state = CodexSessionState()
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_STARTED,
                params = buildJsonObject { put("turnId", "turn-1") },
            ),
        )
        assertTrue(state.turnInFlight)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA,
                params = buildJsonObject {
                    put("itemId", "msg-1")
                    put("delta", "Hello ")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA,
                params = buildJsonObject {
                    put("itemId", "msg-1")
                    put("delta", "Codex!")
                },
            ),
        )
        assertEquals(1, state.items.size)
        assertEquals("Hello Codex!", state.items[0].text)
        assertEquals(ThreadItemType.AgentMessage, state.items[0].type)

        val approvalReq = RpcMessage.Request(
            id = RequestId.Number(55L),
            method = CodexMethods.REQ_COMMAND_EXECUTION_APPROVAL,
            params = buildJsonObject { put("command", "git status") },
        )
        state = CodexStateReducer.onServerRequest(state, approvalReq)
        assertEquals(1, state.pendingRequests.size)
        assertEquals(ServerRequestKind.CommandExecutionApproval, state.pendingRequests[0].kind)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_SERVER_REQUEST_RESOLVED,
                params = buildJsonObject { put("requestId", 55L) },
            ),
        )
        assertTrue(state.pendingRequests.isEmpty())
    }

    @Test
    fun stdioTransportCompletesInitializeHandshakeAndNotificationRoundTrip() = runBlocking {
        val clientToServerOut = PipedOutputStream()
        val clientToServerIn = PipedInputStream(clientToServerOut)
        val serverToClientOut = PipedOutputStream()
        val serverToClientIn = PipedInputStream(serverToClientOut)

        val serverJob = async(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(clientToServerIn, StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(serverToClientOut, StandardCharsets.UTF_8))

            // 1. Read initialize request
            val initFrame = CodexWireCodec.decode(reader.readLine()) as RpcMessage.Request
            assertEquals(CodexMethods.INITIALIZE, initFrame.method)
            val initResp = RpcMessage.Response(
                id = initFrame.id,
                result = CodexWireCodec.json.encodeToJsonElement(
                    InitializeResponse.serializer(),
                    InitializeResponse(
                        userAgent = "codex-app-server/0.177.4",
                        codexHome = "/root/.codex",
                        platformFamily = "unix",
                        platformOs = "linux",
                    ),
                ),
            )
            writer.write(CodexWireCodec.encode(initResp))
            writer.newLine()
            writer.flush()

            // 2. Read initialized notification
            val initializedNotif = CodexWireCodec.decode(reader.readLine()) as RpcMessage.Notification
            assertEquals(CodexMethods.INITIALIZED, initializedNotif.method)

            // 3. Emit a sample server notification
            writer.write(
                CodexWireCodec.encode(
                    RpcMessage.Notification(
                        method = CodexMethods.NOTIFY_TURN_COMPLETED,
                        params = buildJsonObject { put("turnId", "t1") },
                        emittedAtMs = 42L,
                    ),
                ),
            )
            writer.newLine()
            writer.flush()
        }

        val transport = StdioCodexTransport(input = serverToClientIn, output = clientToServerOut)
        val client = CodexRpcClient(transport)
        client.use { rpc ->
            rpc.start()
            val notifDeferred = async { rpc.notifications.first() }
            val resp = rpc.initialize(InitializeParams())
            assertEquals("codex-app-server/0.177.4", resp.userAgent)
            assertEquals("/root/.codex", resp.codexHome)
            val notif = notifDeferred.await()
            assertEquals(CodexMethods.NOTIFY_TURN_COMPLETED, notif.method)
            assertEquals(42L, notif.emittedAtMs)
        }
        serverJob.await()
    }

    @Test
    fun stateReducerFinalizesInProgressItemsOnTurnCompletedAndSuppressesCodeModeWarning() {
        var state = CodexSessionState(activeThreadId = "thr-1")
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_STARTED,
                params = buildJsonObject {
                    put("threadId", "thr-1")
                    put("turnId", "turn-9")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA,
                params = buildJsonObject {
                    put("threadId", "thr-1")
                    put("itemId", "rs-1")
                    put("delta", "Thinking about pelican SVG...")
                },
            ),
        )
        assertTrue(state.turnInFlight)
        assertFalse(state.items.first { it.id == "rs-1" }.completed)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_COMPLETED,
                params = buildJsonObject {
                    put("threadId", "thr-1")
                    put("turnId", "turn-9")
                },
            ),
        )
        assertFalse(state.turnInFlight)
        assertTrue(
            "All in-progress items must be finalized when turn completes so timers stop",
            state.items.all { it.completed },
        )

        val beforeWarning = state.lastWarningMessage
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_CONFIG_WARNING,
                params = buildJsonObject {
                    put(
                        "summary",
                        "Code Mode is enabled, but model `global:deepseek-v4.1-flash` does not advertise Code Mode support.",
                    )
                },
            ),
        )
        assertEquals(beforeWarning, state.lastWarningMessage)
    }
}
