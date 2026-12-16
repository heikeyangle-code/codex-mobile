package app.codex.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

class CodexProtocolDomainTest {

    @Test
    fun approvalResponsesMatchUpstreamV2WireFormat() {
        val cmdJson = CodexWireCodec.json.encodeToString(
            CommandExecutionApprovalResponse.serializer(),
            CommandExecutionApprovalResponse(CommandExecutionApprovalDecision.AcceptForSession),
        )
        assertEquals("""{"decision":"acceptForSession"}""", cmdJson)

        val fileJson = CodexWireCodec.json.encodeToString(
            FileChangeApprovalResponse.serializer(),
            FileChangeApprovalResponse(FileChangeApprovalDecision.Decline),
        )
        assertEquals("""{"decision":"decline"}""", fileJson)

        val userInputJson = CodexWireCodec.json.encodeToString(
            ToolUserInputResponse.serializer(),
            ToolUserInputResponse(mapOf("q1" to ToolUserInputAnswer(listOf("Yes")))),
        )
        assertEquals("""{"answers":{"q1":{"answers":["Yes"]}}}""", userInputJson)

        val mcpJson = CodexWireCodec.json.encodeToString(
            McpElicitationResponse.serializer(),
            McpElicitationResponse(McpElicitationAction.Accept, JsonPrimitive("ok")),
        )
        assertEquals("""{"action":"accept","content":"ok"}""", mcpJson)
    }

    @Test
    fun reducerHandlesHydrationTokenUsagePlanGuardianAndRichItems() {
        val thread = ThreadRecord(
            id = "thr-1",
            name = "Fix auth flow",
            cwd = "/root/projects/demo",
            modelProvider = "openai",
            turns = listOf(
                TurnRecord(
                    id = "turn-1",
                    status = "completed",
                    items = listOf(
                        buildJsonObject {
                            put("id", "u1")
                            put("type", "userMessage")
                            put(
                                "content",
                                buildJsonArray {
                                    add(buildJsonObject {
                                        put("type", "text")
                                        put("text", "Run cargo test")
                                    })
                                },
                            )
                        },
                        buildJsonObject {
                            put("id", "c1")
                            put("type", "commandExecution")
                            put("command", "cargo test")
                            put("cwd", "/root/projects/demo")
                            put("status", "completed")
                            put("exitCode", 0)
                            put("durationMs", 842L)
                            put("aggregatedOutput", "ok. 12 passed")
                        },
                    ),
                ),
            ),
        )

        var state = CodexStateReducer.onThreadHydrated(CodexSessionState(), thread, model = "gpt-5.4")
        assertEquals("thr-1", state.activeThreadId)
        assertEquals("Fix auth flow", state.activeThreadName)
        assertEquals(2, state.items.size)
        assertEquals("Run cargo test", state.items[0].text)
        assertEquals("cargo test", state.items[1].command)
        assertEquals(0, state.items[1].exitCode)
        assertEquals(842L, state.items[1].durationMs)

        // Token usage notification
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_TOKEN_USAGE_UPDATED,
                params = buildJsonObject {
                    put(
                        "tokenUsage",
                        buildJsonObject {
                            put(
                                "total",
                                buildJsonObject {
                                    put("totalTokens", 12000)
                                    put("inputTokens", 10000)
                                    put("cachedInputTokens", 4000)
                                    put("outputTokens", 2000)
                                    put("reasoningOutputTokens", 500)
                                },
                            )
                            put(
                                "last",
                                buildJsonObject {
                                    put("totalTokens", 5000)
                                    put("inputTokens", 4000)
                                    put("cachedInputTokens", 1000)
                                    put("outputTokens", 1000)
                                    put("reasoningOutputTokens", 200)
                                },
                            )
                            put("modelContextWindow", 200000)
                        },
                    )
                },
            ),
        )
        assertNotNull(state.tokenUsage)
        assertEquals(0.02f, state.tokenUsage?.contextUsedPercent ?: 0f, 0.001f)

        // Guardian auto-approval review notification
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_AUTO_APPROVAL_COMPLETED,
                params = buildJsonObject {
                    put("itemId", "c1")
                    put(
                        "review",
                        buildJsonObject {
                            put("status", "approved")
                            put("riskLevel", "low")
                            put("rationale", "Read-only unit test run")
                        },
                    )
                },
            ),
        )
        assertEquals("approved", state.autoReviews["c1"]?.status)
        assertEquals("low", state.autoReviews["c1"]?.riskLevel)

        // Plan update
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_PLAN_UPDATED,
                params = buildJsonObject {
                    put("explanation", "Verifying build")
                    put(
                        "plan",
                        buildJsonArray {
                            add(buildJsonObject {
                                put("step", "Run tests")
                                put("status", "completed")
                            })
                        },
                    )
                },
            ),
        )
        assertEquals(1, state.plan?.plan?.size)
        assertEquals("Run tests", state.plan?.plan?.first()?.step)
    }

    @Test
    fun codexClientDomainCallsRoundTripOverLoopbackStdio() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut)

        val mockServer = async(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(serverIn, StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(serverOut, StandardCharsets.UTF_8))
            fun send(msg: RpcMessage) {
                writer.write(CodexWireCodec.encode(msg))
                writer.newLine()
                writer.flush()
            }
            while (true) {
                val line = reader.readLine() ?: break
                val msg = CodexWireCodec.decode(line)
                if (msg !is RpcMessage.Request) continue
                when (msg.method) {
                    CodexMethods.ACCOUNT_READ -> send(
                        RpcMessage.Response(
                            msg.id,
                            CodexWireCodec.json.encodeToJsonElement(
                                GetAccountResponse.serializer(),
                                GetAccountResponse(
                                    account = Account.Chatgpt(email = "dev@example.com", planType = "pro"),
                                    requiresOpenaiAuth = true,
                                ),
                            ),
                        ),
                    )

                    CodexMethods.MODEL_LIST -> send(
                        RpcMessage.Response(
                            msg.id,
                            CodexWireCodec.json.encodeToJsonElement(
                                ModelListResponse.serializer(),
                                ModelListResponse(
                                    data = listOf(
                                        ModelInfo(
                                            id = "gpt-5.4",
                                            model = "gpt-5.4",
                                            displayName = "GPT-5.4",
                                            inputModalities = listOf("text", "image"),
                                            isDefault = true,
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    )

                    CodexMethods.THREAD_START -> send(
                        RpcMessage.Response(
                            msg.id,
                            CodexWireCodec.json.encodeToJsonElement(
                                ThreadStartResponse.serializer(),
                                ThreadStartResponse(
                                    thread = ThreadRecord(id = "thr-live", cwd = "/root/projects/default"),
                                    model = "gpt-5.4",
                                    modelProvider = "openai",
                                    cwd = "/root/projects/default",
                                ),
                            ),
                        ),
                    )

                    else -> send(RpcMessage.Response(msg.id, buildJsonObject {}))
                }
            }
        }

        val rpc = CodexRpcClient(StdioCodexTransport(clientIn, clientOut))
        rpc.use { clientRpc ->
            clientRpc.start()
            val client = CodexClient(clientRpc)

            val acct = client.account.read()
            assertTrue(acct.account is Account.Chatgpt)
            assertEquals("dev@example.com", (acct.account as Account.Chatgpt).email)

            val models = client.models.list()
            assertEquals(1, models.data.size)
            assertTrue(models.data.first().supportsVision)

            val started = client.threads.start(ThreadStartParams(cwd = "/root/projects/default"))
            assertEquals("thr-live", started.thread.id)
        }
        mockServer.await()
    }

    @Test
    fun reducerBatchCoalescingMatchesSequentialAndBumpsStreamRevision() {
        val initial = CodexStateReducer.onNotification(
            CodexSessionState(activeThreadId = "thr-batch"),
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_STARTED,
                params = buildJsonObject {
                    put("threadId", "thr-batch")
                    put("turn", buildJsonObject { put("id", "turn-1") })
                },
            ),
        )

        val notifications = buildList {
            for (i in 0 until 80) {
                add(
                    RpcMessage.Notification(
                        method = CodexMethods.NOTIFY_REASONING_TEXT_DELTA,
                        params = buildJsonObject {
                            put("threadId", "thr-batch")
                            put("itemId", "rs-1")
                            put("delta", "r$i ")
                        },
                    ),
                )
            }
            for (i in 0 until 60) {
                add(
                    RpcMessage.Notification(
                        method = CodexMethods.NOTIFY_COMMAND_OUTPUT_DELTA,
                        params = buildJsonObject {
                            put("threadId", "thr-batch")
                            put("itemId", "cmd-1")
                            put("delta", "line $i\n")
                        },
                    ),
                )
            }
            for (i in 0 until 100) {
                add(
                    RpcMessage.Notification(
                        method = CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA,
                        params = buildJsonObject {
                            put("threadId", "thr-batch")
                            put("itemId", "msg-1")
                            put("delta", "tok$i ")
                        },
                    ),
                )
            }
        }

        var sequential = initial
        for (n in notifications) {
            sequential = CodexStateReducer.onNotification(sequential, n)
        }
        val batched = CodexStateReducer.onNotificationsBatch(initial, notifications)

        assertEquals(sequential.items.size, batched.items.size)
        for (idx in sequential.items.indices) {
            assertEquals(sequential.items[idx].id, batched.items[idx].id)
            assertEquals(sequential.items[idx].text, batched.items[idx].text)
            assertEquals(sequential.items[idx].summary, batched.items[idx].summary)
        }
        assertTrue("Batched streamRevision must strictly increase", batched.streamRevision > initial.streamRevision)
    }
}

