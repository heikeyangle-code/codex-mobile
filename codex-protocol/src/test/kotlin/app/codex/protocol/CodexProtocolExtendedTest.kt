package app.codex.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexProtocolExtendedTest {

    @Test
    fun `initialize capabilities default to experimentalApi and requiredHumanApproval`() {
        val caps = InitializeCapabilities()
        assertTrue(caps.experimentalApi)
        assertTrue(caps.requiredHumanApproval)
    }

    @Test
    fun `reducer tracks goal, prediction, resting state, readState, and diff stats`() {
        var state = CodexSessionState(activeThreadId = "thr_1")

        // Goal updated
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_GOAL_UPDATED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put(
                        "goal",
                        buildJsonObject {
                            put("threadId", "thr_1")
                            put("objective", "Ship flagship frontend")
                            put("status", "active")
                            put("tokensUsed", 12_400)
                            put("timeUsedSeconds", 3660)
                        },
                    )
                },
            ),
        )
        assertEquals("Ship flagship frontend", state.goal?.objective)
        assertEquals(ThreadGoalStatus.Active, state.goal?.status)
        assertEquals(3660L, state.goal?.timeUsedSeconds)

        // Persistent resting status
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_STATUS_CHANGED,
                params = buildJsonObject {
                    put("status", buildJsonObject { put("type", "resting") })
                },
            ),
        )
        assertTrue(state.isPersistentResting)
        assertFalse(state.turnInFlight)

        // Prediction ghost text
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_PREDICTION_UPDATED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("sourceTurnId", "turn_9")
                    put("result", buildJsonObject { put("text", "Run ./gradlew test to verify") })
                },
            ),
        )
        assertEquals("Run ./gradlew test to verify", state.prediction?.text)

        // Optimistic-lock readState
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_READ_STATE_CHANGED,
                params = buildJsonObject {
                    put("threadId", "thr_2")
                    put(
                        "readState",
                        buildJsonObject {
                            put("revision", "rev-42")
                            put("firstUnread", buildJsonObject { put("turnId", "turn_3") })
                        },
                    )
                },
            ),
        )
        assertTrue(state.readStateByThread["thr_2"]?.hasUnread == true)
        assertEquals("rev-42", state.readStateByThread["thr_2"]?.revision)

        // Diff stats calculation
        val sampleDiff = """
            diff --git a/App.kt b/App.kt
            --- a/App.kt
            +++ b/App.kt
            @@ -1,2 +1,3 @@
            -val old = 1
            +val next = 2
            +val extra = 3
        """.trimIndent()
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_DIFF_UPDATED,
                params = buildJsonObject { put("diff", sampleDiff) },
            ),
        )
        assertEquals(2, state.diffStats.added)
        assertEquals(1, state.diffStats.removed)
        assertEquals(1, state.diffStats.fileCount)

        // Strict review required & goal cleared
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_STRICT_REVIEW_REQUIRED,
                params = buildJsonObject { put("reason", "tooManyDenials") },
            ),
        )
        assertTrue(state.strictReviewRequired)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_GOAL_CLEARED,
                params = buildJsonObject { put("threadId", "thr_1") },
            ),
        )
        assertNull(state.goal)
    }

    @Test
    fun `fault tolerance classifies -32600 variants and enforces 12 MiB inline attachment guard`() {
        val noRollout = CodexFaultTolerance.classifyRpcError(-32600, "no rollout found for thread thr_x")
        assertEquals(CodexFaultTolerance.StructuredRpcError.NoRolloutFound, noRollout)

        val conflict = CodexFaultTolerance.classifyRpcError(-32600, "readStateConflict: expected rev-1")
        assertEquals(CodexFaultTolerance.StructuredRpcError.ReadStateConflict, conflict)

        val cfg = CodexFaultTolerance.classifyRpcError(-32600, "failed to load configuration:42:7 invalid TOML")
        assertTrue(cfg is CodexFaultTolerance.StructuredRpcError.ConfigSyntaxError)
        val cfgErr = cfg as CodexFaultTolerance.StructuredRpcError.ConfigSyntaxError
        assertEquals(42, cfgErr.line)
        assertEquals(7, cfgErr.column)

        val rate = CodexFaultTolerance.classifyRpcError(-32001, "Rate limit reached, try again in 18s")
        assertTrue(rate is CodexFaultTolerance.StructuredRpcError.RateLimited)
        assertEquals(18, (rate as CodexFaultTolerance.StructuredRpcError.RateLimited).retryAfterSeconds)

        assertFalse(CodexFaultTolerance.exceedsInlineFrameBudget(5L * 1024 * 1024))
        assertTrue(CodexFaultTolerance.exceedsInlineFrameBudget(10L * 1024 * 1024))
    }

    @Test
    fun `queued submission builds concise preview text`() {
        val q = QueuedSubmission(
            id = "q_1",
            input = listOf(
                UserInput.Text("Check"),
                UserInput.Mention(name = "MainActivity.kt", path = "app/MainActivity.kt"),
                UserInput.Skill(name = "review", path = "/skills/review"),
            ),
        )
        assertNotNull(q.previewText)
        assertEquals("Check @MainActivity.kt \$review", q.previewText)
    }

    @Test
    fun `reducer surfaces turn error on turn completed and isolates ephemeral side chat notifications`() {
        var state = CodexSessionState(activeThreadId = "thr_main", turnInFlight = true, activeTurnId = "turn_1")

        // Notification belonging to an ephemeral side-chat thread MUST NOT pollute main thread
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA,
                params = buildJsonObject {
                    put("threadId", "thr_side_ephemeral")
                    put("itemId", "side_item_1")
                    put("delta", "Side chat answer should stay isolated")
                },
            ),
        )
        assertTrue(state.items.isEmpty())

        // Harmless custom-model metadata warning should be suppressed cleanly
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_WARNING,
                params = buildJsonObject {
                    put("message", "Model metadata for `deepseek-flash` not found. Defaulting to fallback metadata.")
                },
            ),
        )
        assertNull(state.lastWarningMessage)

        // turn/completed with failed status and error object MUST surface to lastErrorMessage
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_COMPLETED,
                params = buildJsonObject {
                    put("threadId", "thr_main")
                    put(
                        "turn",
                        buildJsonObject {
                            put("id", "turn_1")
                            put("status", "failed")
                            put(
                                "error",
                                buildJsonObject {
                                    put("message", "upstream provider HTTP 400: unsupported reasoning_effort")
                                },
                            )
                        },
                    )
                },
            ),
        )
        assertFalse(state.turnInFlight)
        assertEquals("upstream provider HTTP 400: unsupported reasoning_effort", state.lastErrorMessage)
    }

    @Test
    fun `reducer handles all 12 newly aligned notifications and gateway oauth changes`() {
        var state = CodexSessionState(activeThreadId = "thr_1")

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_SAMPLE_TEXT_DELTA,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("delta", "draft reply ")
                },
            ),
        )
        assertEquals("draft reply ", state.sampleStreamText)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_ENV_CONNECTED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("environmentId", "env_prod")
                },
            ),
        )
        assertEquals(true, state.environmentConnected)
        assertEquals("env_prod", state.environmentStatusDetail)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_THREAD_ENV_DISCONNECTED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("reason", "idle timeout")
                },
            ),
        )
        assertEquals(false, state.environmentConnected)
        assertEquals("idle timeout", state.environmentStatusDetail)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_TURN_MODERATION_METADATA,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("category", "policy_check")
                },
            ),
        )
        assertEquals("policy_check", state.moderationNotice)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_RAW_RESPONSE_ITEM_COMPLETED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("type", "message")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_RAW_RESPONSE_COMPLETED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("type", "response.completed")
                },
            ),
        )
        assertEquals(2L, state.rawResponseCompletedCount)
        assertEquals("response.completed", state.lastRawResponseSummary)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_MCP_EVENT_STREAM,
                params = buildJsonObject {
                    put("serverName", "github")
                    put("eventType", "tools/list_changed")
                    put("message", "Refreshed 12 tools")
                },
                emittedAtMs = 1_700_000_000_000L,
            ),
        )
        assertEquals(1, state.mcpEventLog.size)
        assertEquals("github", state.mcpEventLog.first().serverName)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_UPDATED,
                params = buildJsonObject {
                    put("sessionId", "fs_1")
                    put(
                        "files",
                        kotlinx.serialization.json.buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("root", "/repo")
                                    put("path", "src/Main.kt")
                                    put("file_name", "Main.kt")
                                    put("score", 95)
                                },
                            )
                        },
                    )
                },
            ),
        )
        assertEquals("fs_1", state.fuzzySearchSessionId)
        assertEquals(1, state.fuzzySearchMatches.size)
        assertFalse(state.fuzzySearchCompleted)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_COMPLETED,
                params = buildJsonObject { put("sessionId", "fs_1") },
            ),
        )
        assertEquals(true, state.fuzzySearchCompleted)

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_COMMAND_EXEC_OUTPUT_DELTA,
                params = buildJsonObject {
                    put("processId", "p1")
                    put("delta", "hello ")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_PROCESS_OUTPUT_DELTA,
                params = buildJsonObject {
                    put("processId", "p1")
                    put("delta", "world")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_PROCESS_EXITED,
                params = buildJsonObject {
                    put("processId", "p1")
                    put("exitCode", 0)
                },
            ),
        )
        assertEquals("hello world", state.processOutputById["p1"])
        assertEquals(0, state.processExitCodeById["p1"])

        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.ACCOUNT_GATEWAY_OAUTH_CHANGED,
                params = buildJsonObject { put("provider", "corp") },
            ),
        )
        assertEquals(1L, state.gatewayOAuthEpoch)
    }
}
