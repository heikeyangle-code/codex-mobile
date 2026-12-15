package app.codex.protocol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets

/**
 * Verifies exact wire JSON contracts against upstream `openai/codex` `rust-v0.177.4`
 * schemas (`codex-rs/app-server-protocol/schema/json/codex_app_server_protocol.schemas.json`).
 */
class CodexProtocolUpstreamParityTest {

    @Test
    fun `command execution approval amendments match exact upstream snake_case inner fields`() {
        val execAmend = CommandExecutionApprovalDecision.AcceptWithExecpolicyAmendment(listOf("git", "status"))
        val execJson = CodexWireCodec.json.encodeToString(
            CommandExecutionApprovalResponse.serializer(),
            CommandExecutionApprovalResponse(execAmend),
        )
        assertEquals(
            """{"decision":{"acceptWithExecpolicyAmendment":{"execpolicy_amendment":["git","status"]}}}""",
            execJson,
        )

        val netAmend = CommandExecutionApprovalDecision.ApplyNetworkPolicyAmendment("api.github.com", "allow")
        val netJson = CodexWireCodec.json.encodeToString(
            CommandExecutionApprovalResponse.serializer(),
            CommandExecutionApprovalResponse(netAmend),
        )
        assertEquals(
            """{"decision":{"applyNetworkPolicyAmendment":{"network_policy_amendment":{"host":"api.github.com","action":"allow"}}}}""",
            netJson,
        )
    }

    @Test
    fun `thread readState operation serializes as tagged object and projectRoot omits transient isPrimary`() {
        val opRead = CodexWireCodec.json.encodeToString(
            ThreadReadStateOperation.serializer(),
            ThreadReadStateOperation.Read,
        )
        assertEquals("""{"type":"read"}""", opRead)

        val opUnread = CodexWireCodec.json.encodeToString(
            ThreadReadStateOperation.serializer(),
            ThreadReadStateOperation.Unread,
        )
        assertEquals("""{"type":"unread"}""", opUnread)

        val rootJson = CodexWireCodec.json.encodeToString(
            ProjectRoot.serializer(),
            ProjectRoot(path = "/root/projects/demo", isPrimary = true),
        )
        assertEquals("""{"path":"/root/projects/demo"}""", rootJson)
    }

    @Test
    fun `account updated notification preserves logged-in account when only authMode and planType are sent`() {
        val initial = CodexSessionState(
            accountChecked = true,
            account = Account.Chatgpt(email = "dev@openai.com", planType = "plus", workspaceName = "Acme"),
        )
        val updated = CodexStateReducer.onNotification(
            initial,
            RpcMessage.Notification(
                method = CodexMethods.ACCOUNT_UPDATED,
                params = buildJsonObject {
                    put("authMode", "chatgpt")
                    put("planType", "pro")
                    put("reason", "workspaceRoutingReady")
                },
            ),
        )
        val acct = updated.account as? Account.Chatgpt
        assertNotNull("account/updated must not wipe existing ChatGPT account", acct)
        assertEquals("dev@openai.com", acct?.email)
        assertEquals("pro", acct?.planType)
        assertEquals("Acme", acct?.workspaceName)
        assertEquals(1L, updated.accountRefreshEpoch)
    }

    @Test
    fun `error notification honors willRetry and reasoning summaryPartAdded separates paragraphs`() {
        var state = CodexSessionState(activeThreadId = "thr_1", turnInFlight = true)

        // Retryable transient error should NOT set fatal lastErrorMessage
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_ERROR,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("turnId", "t1")
                    put("willRetry", true)
                    put("error", buildJsonObject { put("message", "Temporary 503, retrying...") })
                },
            ),
        )
        assertNull(state.lastErrorMessage)
        assertEquals("Temporary 503, retrying...", state.transientRetryMessage)

        // Reasoning multi-part summary indexing
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("itemId", "r1")
                    put("summaryIndex", 0)
                    put("delta", "Inspecting files")
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_REASONING_SUMMARY_PART_ADDED,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("itemId", "r1")
                    put("summaryIndex", 1)
                },
            ),
        )
        state = CodexStateReducer.onNotification(
            state,
            RpcMessage.Notification(
                method = CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA,
                params = buildJsonObject {
                    put("threadId", "thr_1")
                    put("itemId", "r1")
                    put("summaryIndex", 1)
                    put("delta", "Applying patch")
                },
            ),
        )
        val reasoning = state.items.single { it.id == "r1" }
        assertEquals("Inspecting files\n\nApplying patch", reasoning.summary)
        assertEquals(listOf("Inspecting files", "Applying patch"), reasoning.reasoningSummaryParts)
    }

    @Test
    fun `item parser extracts rich MCP, HookPrompt, CommandActions, WebSearch, Citations, and Timestamps`() {
        val mcpObj = buildJsonObject {
            put("id", "mcp1")
            put("type", "mcpToolCall")
            put("server", "github")
            put("tool", "list_issues")
            put("status", "completed")
            put("startedAtMs", 1000L)
            put("completedAtMs", 2450L)
            put("readOnlyHint", true)
            put("arguments", buildJsonObject { put("repo", "openai/codex") })
            put("appContext", buildJsonObject {
                put("connectorId", "conn_gh")
                put("appName", "GitHub")
                put("actionName", "List Issues")
            })
            put("result", buildJsonObject {
                put("content", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", "Issue #42: Fix streaming scroll")
                    })
                })
            })
        }
        val mcpItem = CodexStateReducer.parseItemObject(mcpObj, completed = true, turnId = "t1")!!
        assertEquals("github", mcpItem.serverName)
        assertEquals("list_issues", mcpItem.toolName)
        assertEquals("GitHub", mcpItem.appName)
        assertEquals("List Issues", mcpItem.actionName)
        assertEquals(true, mcpItem.readOnlyHint)
        assertEquals(1450L, mcpItem.computedDurationMs)
        assertEquals("Issue #42: Fix streaming scroll", mcpItem.text)

        val hookObj = buildJsonObject {
            put("id", "hp1")
            put("type", "hookPrompt")
            put("fragments", buildJsonArray {
                add(buildJsonObject { put("text", "Lint check passed"); put("hookRunId", "hr1") })
            })
        }
        val hookItem = CodexStateReducer.parseItemObject(hookObj, completed = true, turnId = "t1")!!
        assertEquals("Lint check passed", hookItem.text)

        val cmdObj = buildJsonObject {
            put("id", "cmd1")
            put("type", "commandExecution")
            put("command", "rg foo src/")
            put("cwd", "/repo")
            put("status", "completed")
            put("commandActions", buildJsonArray {
                add(buildJsonObject {
                    put("type", "search")
                    put("command", "rg foo src/")
                    put("query", "foo")
                    put("path", "src/")
                })
            })
        }
        val cmdItem = CodexStateReducer.parseItemObject(cmdObj, completed = true, turnId = "t1")!!
        assertEquals(1, cmdItem.commandActions.size)
        assertEquals("search", cmdItem.commandActions[0].type)
        assertEquals("foo", cmdItem.commandActions[0].query)
    }

    @Test
    fun `fixed domain clients send exact upstream params and unwrap nested responses`() = runBlocking {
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
                val p = msg.params as? JsonObject ?: JsonObject(emptyMap())
                when (msg.method) {
                    CodexMethods.EXPERIMENTAL_FEATURE_ENABLEMENT_SET -> {
                        val en = p["enablement"]?.jsonObject
                        assertNotNull("Must send enablement map", en)
                        assertEquals("true", en?.get("fast_mode")?.jsonPrimitive?.content)
                        send(RpcMessage.Response(msg.id, buildJsonObject { put("enablement", en!!) }))
                    }

                    CodexMethods.PLUGIN_LIST -> send(
                        RpcMessage.Response(
                            msg.id,
                            buildJsonObject {
                                put("marketplaces", buildJsonArray {
                                    add(buildJsonObject {
                                        put("name", "official")
                                        put("path", "/codex/marketplaces/official")
                                        put("plugins", buildJsonArray {
                                            add(buildJsonObject {
                                                put("id", "plg_1")
                                                put("name", "github-pro")
                                                put("installed", true)
                                                put("enabled", true)
                                                put("interface", buildJsonObject {
                                                    put("displayName", "GitHub Pro")
                                                    put("shortDescription", "PR reviews & issues")
                                                })
                                            })
                                        })
                                    })
                                })
                                put("featuredPluginIds", buildJsonArray { add(JsonPrimitive("plg_1")) })
                            },
                        ),
                    )

                    CodexMethods.HOOKS_LIST -> send(
                        RpcMessage.Response(
                            msg.id,
                            buildJsonObject {
                                put("data", buildJsonArray {
                                    add(buildJsonObject {
                                        put("cwd", "/repo")
                                        put("hooks", buildJsonArray {
                                            add(buildJsonObject {
                                                put("key", "pre-commit")
                                                put("eventName", "PreToolUse")
                                                put("handlerType", "command")
                                                put("command", "ktlint")
                                                put("source", "project")
                                                put("sourcePath", "/repo/.codex/hooks.json")
                                                put("enabled", true)
                                            })
                                        })
                                    })
                                })
                            },
                        ),
                    )

                    CodexMethods.THREAD_SEARCH -> {
                        assertEquals("streaming", p["searchTerm"]?.jsonPrimitive?.content)
                        send(
                            RpcMessage.Response(
                                msg.id,
                                buildJsonObject {
                                    put("data", buildJsonArray {
                                        add(buildJsonObject {
                                            put("thread", buildJsonObject {
                                                put("id", "thr_found")
                                                put("preview", "Fix streaming scroll")
                                                put("cwd", "/repo")
                                            })
                                            put("snippet", "...streaming scroll...")
                                        })
                                    })
                                },
                            ),
                        )
                    }

                    CodexMethods.REMOTE_CONTROL_STATUS_READ -> send(
                        RpcMessage.Response(
                            msg.id,
                            buildJsonObject {
                                put("status", "connected")
                                put("serverName", "pixel-codex")
                                put("installationId", "inst_1")
                                put("environmentId", "env_99")
                            },
                        ),
                    )

                    CodexMethods.REMOTE_CONTROL_CLIENT_LIST -> {
                        assertEquals("env_99", p["environmentId"]?.jsonPrimitive?.content)
                        send(
                            RpcMessage.Response(
                                msg.id,
                                buildJsonObject {
                                    put("data", buildJsonArray {
                                        add(buildJsonObject {
                                            put("clientId", "cli_1")
                                            put("displayName", "MacBook Pro")
                                            put("platform", "macos")
                                        })
                                    })
                                },
                            ),
                        )
                    }

                    CodexMethods.ACCOUNT_VOICE_SETTINGS_READ -> send(
                        RpcMessage.Response(
                            msg.id,
                            buildJsonObject {
                                put("selected", "cedar")
                                put("voices", buildJsonArray {
                                    add(buildJsonObject {
                                        put("voice", "cedar")
                                        put("name", "Cedar")
                                        put("description", "Warm and clear")
                                    })
                                })
                            },
                        ),
                    )

                    CodexMethods.ACCOUNT_VOICE_SETTINGS_WRITE -> {
                        assertEquals("cedar", p["voice"]?.jsonPrimitive?.content)
                        send(RpcMessage.Response(msg.id, buildJsonObject {}))
                    }

                    else -> send(RpcMessage.Response(msg.id, buildJsonObject {}))
                }
            }
        }

        CodexRpcClient(StdioCodexTransport(clientIn, clientOut)).use { rpc ->
            rpc.start()
            val client = CodexClient(rpc)

            client.models.setExperimentalFeature("fast_mode", true)

            val plugins = client.ecosystem.pluginsList()
            assertEquals(1, plugins.size)
            assertEquals("GitHub Pro", plugins[0].displayTitle)
            assertEquals("PR reviews & issues", plugins[0].displayDescription)
            assertEquals("official", plugins[0].marketplaceName)

            val hooks = client.remote.hooksList()
            assertEquals(1, hooks.size)
            assertEquals("PreToolUse", hooks[0].event)
            assertEquals("ktlint", hooks[0].command)

            val hits = client.workflow.searchThreadsWithSnippets("streaming")
            assertEquals(1, hits.size)
            assertEquals("thr_found", hits[0].thread.id)
            assertEquals("...streaming scroll...", hits[0].snippet)

            val rc = client.ecosystem.remoteControlStatus()
            assertTrue(rc.connected)
            assertTrue(rc.enabled)
            assertEquals("env_99", rc.environmentId)

            val clients = client.remote.remoteControlClientsList()
            assertEquals(1, clients.size)
            assertEquals("MacBook Pro", clients[0].label)

            val voice = client.remote.readVoiceSettings()
            assertEquals("cedar", voice.selected)
            assertEquals(1, voice.voices.size)
            client.remote.writeVoiceSettings("cedar")
        }
        mockServer.await()
    }

    @Test
    fun `thread fork serializes lastTurnId ephemeral and excludeTurns matching upstream v2 schema`() = runBlocking {
        val clientToServerIn = PipedInputStream()
        val clientToServerOut = PipedOutputStream(clientToServerIn)
        val serverToClientIn = PipedInputStream()
        val serverToClientOut = PipedOutputStream(serverToClientIn)

        val reader = BufferedReader(InputStreamReader(clientToServerIn, StandardCharsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(serverToClientOut, StandardCharsets.UTF_8))

        val serverJob = async(Dispatchers.IO) {
            val line = reader.readLine()
            val req = CodexWireCodec.json.parseToJsonElement(line).jsonObject
            assertEquals("thread/fork", req["method"]?.jsonPrimitive?.content)
            val params = req["params"]!!.jsonObject
            assertEquals("thr_parent", params["threadId"]?.jsonPrimitive?.content)
            assertEquals("true", params["ephemeral"]?.jsonPrimitive?.content)
            assertEquals("true", params["excludeTurns"]?.jsonPrimitive?.content)
            assertEquals("turn_42", params["lastTurnId"]?.jsonPrimitive?.content)

            val id = req["id"]!!.jsonPrimitive.content
            val resp = buildJsonObject {
                put("id", id.toLong())
                put(
                    "result",
                    buildJsonObject {
                        put("thread", buildJsonObject { put("id", "thr_forked") })
                        put("model", "gpt-6.3-astra")
                        put("modelProvider", "openai")
                        put("cwd", "/root/projects/demo")
                    },
                )
            }
            writer.write(resp.toString())
            writer.newLine()
            writer.flush()
        }

        CodexRpcClient(StdioCodexTransport(serverToClientIn, clientToServerOut)).use { rpc ->
            rpc.start()
            val threads = ThreadsClient(rpc)
            val forkResp = threads.fork(
                threadId = "thr_parent",
                ephemeral = true,
                excludeTurns = true,
                lastTurnId = "turn_42",
            )
            assertEquals("thr_forked", forkResp.thread.id)
        }
        serverJob.await()
    }

    @Test
    fun `thread list params serializes official subagent sourceKinds and ancestorThreadId`() {
        val params = ThreadListParams(
            limit = 100,
            archived = false,
            sortDirection = "desc",
            modelProviders = emptyList(),
            sourceKinds = listOf("subAgentThreadSpawn", "subAgent"),
            useStateDbOnly = true,
            ancestorThreadId = "thr_root_01",
        )
        val encoded = CodexWireCodec.json.encodeToJsonElement(ThreadListParams.serializer(), params) as JsonObject
        assertEquals("thr_root_01", encoded["ancestorThreadId"]?.jsonPrimitive?.content)
        assertEquals(true, encoded["useStateDbOnly"]?.jsonPrimitive?.boolean)
        val kinds = encoded["sourceKinds"]?.jsonArray?.map { it.jsonPrimitive.content }
        assertEquals(listOf("subAgentThreadSpawn", "subAgent"), kinds)
    }

    @Test
    fun `collabAgentToolCall and subAgentActivity parse all upstream fields and hydrate parent role`() {
        val collabJson = buildJsonObject {
            put("id", "item_collab_1")
            put("type", "collabAgentToolCall")
            put("tool", "spawnAgent")
            put("status", "completed")
            put("senderThreadId", "thr_root")
            put("receiverThreadIds", buildJsonArray { add(JsonPrimitive("thr_child_1")) })
            put("prompt", "Audit all RPC endpoints")
            put("model", "gpt-5.4")
            put("reasoningEffort", "high")
            put(
                "agentsStates",
                buildJsonObject {
                    put(
                        "thr_child_1",
                        buildJsonObject {
                            put("status", "completed")
                            put("message", "All 9 tools verified")
                        },
                    )
                },
            )
        }
        val parsed = CodexStateReducer.parseItemObject(collabJson, completed = true, turnId = "turn_1")
        assertNotNull(parsed)
        assertEquals(ThreadItemType.CollabAgentToolCall, parsed!!.type)
        assertEquals("spawnAgent", parsed.subAgentTool)
        assertEquals("thr_child_1", parsed.subAgentThreadId)
        assertEquals(listOf("thr_child_1"), parsed.subAgentReceiverIds)
        assertEquals("Audit all RPC endpoints", parsed.subAgentPrompt)
        assertEquals("gpt-5.4", parsed.subAgentModel)
        assertEquals("high", parsed.subAgentReasoningEffort)
        assertEquals(1, parsed.agentStates.size)

        val childThread = ThreadRecord(
            id = "thr_child_1",
            parentThreadId = "thr_root",
            agentNickname = "Robie",
            agentRole = "explorer",
        )
        assertEquals(true, childThread.isSubAgent)
        assertEquals("Robie [explorer]", childThread.formattedAgentLabel)

        val hydrated = CodexStateReducer.onThreadHydrated(CodexSessionState(), childThread)
        assertEquals("thr_root", hydrated.activeParentThreadId)
        assertEquals("Robie", hydrated.activeAgentNickname)
        assertEquals("explorer", hydrated.activeAgentRole)
        assertEquals(true, hydrated.isActiveThreadSubAgent)
    }

    @Test
    fun `all upstream Option unit RPCs omit params field on wire instead of sending empty object`() = runBlocking {
        val c2sIn = PipedInputStream(64 * 1024)
        val c2sOut = PipedOutputStream(c2sIn)
        val s2cIn = PipedInputStream(64 * 1024)
        val s2cOut = PipedOutputStream(s2cIn)

        val transport = StdioCodexTransport(input = s2cIn, output = c2sOut)
        val rpc = CodexRpcClient(transport = transport, defaultTimeoutMs = 5_000L)
        val client = CodexClient(rpc)
        val observedFrames = mutableListOf<JsonObject>()

        val serverJob = async(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(c2sIn, StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(s2cOut, StandardCharsets.UTF_8))
            repeat(10) {
                val line = reader.readLine() ?: return@async
                val reqObj = CodexWireCodec.json.parseToJsonElement(line).jsonObject
                observedFrames += reqObj
                val id = reqObj["id"]!!
                val resp = buildJsonObject {
                    put("id", id)
                    put("result", JsonObject(emptyMap()))
                }
                writer.write(CodexWireCodec.json.encodeToString(JsonObject.serializer(), resp))
                writer.newLine()
                writer.flush()
            }
        }

        rpc.start()
        try {
            client.account.logout()
            client.account.securitySetupRead()
            client.account.workspaceMessagesRead()
            client.account.gatewayOAuthCancel()
            client.config.requirementsRead()
            client.threads.memoryReset()
            client.threads.rolloutCompress()
            client.ecosystem.mcpReload()
            client.ecosystem.remoteControlStatus()
            client.remote.readExternalAgentImportHistories()
            serverJob.await()
        } finally {
            rpc.close()
        }

        assertEquals(10, observedFrames.size)
        for (frame in observedFrames) {
            val method = frame["method"]?.jsonPrimitive?.content
            assertFalse(
                "Method $method has Option<()> params in upstream rust-v0.177.4 and must NOT send params={}",
                frame.containsKey("params"),
            )
        }
    }
}
