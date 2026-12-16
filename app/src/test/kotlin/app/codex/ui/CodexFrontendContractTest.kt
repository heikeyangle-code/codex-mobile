package app.codex.ui

import androidx.compose.ui.graphics.Color
import app.codex.ui.cards.isDestructiveCommand
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.workspace.CodexWorkspaceController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexFrontendContractTest {

    @Test
    fun `codex charcoal dark palette matches 7-tier surface tokens and AMOLED override`() {
        val dark = CodexPalette.resolve(CodexThemePreset.Codex, isDark = true, amoledPureBlack = false)
        assertEquals(Color(0xFF141414), dark.bgUnder)
        assertEquals(Color(0xFF181818), dark.bg)
        assertEquals(Color(0xFF1F1F1F), dark.surfaceWell)
        assertEquals(Color(0xFF222222), dark.surface)
        assertEquals(Color(0xFF272727), dark.surfaceDock)
        assertEquals(Color(0xFF2C2C2C), dark.surfaceRaised)
        assertEquals(Color(0xFF343434), dark.surfaceElevated)
        assertEquals(Color(0xFF339CFF), dark.accent)
        assertEquals(Color(0xFF40C977), dark.diffAddedFg)
        assertEquals(Color(0xFFFA423E), dark.diffRemovedFg)

        val amoled = CodexPalette.resolve(CodexThemePreset.Codex, isDark = true, amoledPureBlack = true)
        assertEquals(Color(0xFF000000), amoled.bgUnder)
        assertEquals(Color(0xFF000000), amoled.bg)
    }

    @Test
    fun `destructive command detector flags high-risk shell operations and ignores safe commands`() {
        assertTrue(isDestructiveCommand("rm -rf /tmp/build"))
        assertTrue(isDestructiveCommand("git reset --hard HEAD~3"))
        assertTrue(isDestructiveCommand("sudo apt-get purge python3"))
        assertFalse(isDestructiveCommand("git status --short"))
        assertFalse(isDestructiveCommand("./gradlew :app:testDebugUnitTest"))
    }

    @Test
    fun `workspace controller batches and consumes inline diff annotations cleanly`() {
        val ctrl = CodexWorkspaceController()
        assertNull(ctrl.consumeAnnotationsPrompt())
        ctrl.addInlineAnnotation("app/MainActivity.kt", 42, "enableEdgeToEdge()", "Ensure contrast on light theme")
        ctrl.addInlineAnnotation("app/CodexTheme.kt", 99, "val bg = Color(0xFF181818)", "Keep neutral charcoal")
        val prompt = ctrl.consumeAnnotationsPrompt()
        assertNotNull(prompt)
        assertTrue(prompt!!.contains("app/MainActivity.kt:42"))
        assertTrue(prompt.contains("app/CodexTheme.kt:99"))
        assertNull(ctrl.consumeAnnotationsPrompt())
    }

    @Test
    fun `short model name formatter strips redundant provider namespace prefixes`() {
        assertEquals("deepseek-v4.1-flash", app.codex.ui.chat.formatShortModelName("global:deepseek-v4.1-flash"))
        assertEquals("gpt-5.4", app.codex.ui.chat.formatShortModelName("openai/gpt-5.4"))
        assertEquals("claude-sonnet-4-6", app.codex.ui.chat.formatShortModelName("anthropic/claude-sonnet-4-6"))
        assertEquals("Codex", app.codex.ui.chat.formatShortModelName("   "))
    }

    @Test
    fun `human thread title resolution suppresses raw uuid fragments and falls back to first user line`() {
        assertTrue(app.codex.ui.chat.isRawUuidLike("01a278bb-149", "01a278bb-149f-7000-8000-000000000001"))
        assertFalse(app.codex.ui.chat.isRawUuidLike("Fix gateway retry logic", "01a278bb-149f-7000"))

        val userItem = app.codex.protocol.TranscriptItem(
            id = "u1",
            type = app.codex.protocol.ThreadItemType.UserMessage,
            text = "Audit all RPC endpoints\nSecond line",
        )
        assertEquals(
            "Audit all RPC endpoints",
            app.codex.ui.chat.resolveHumanThreadTitle("01a278bb-149", "01a278bb-149f-7000", listOf(userItem)),
        )
        assertEquals(
            "Custom Title",
            app.codex.ui.chat.resolveHumanThreadTitle("Custom Title", "01a278bb-149f-7000", listOf(userItem)),
        )
    }

    @Test
    fun `inline composer autocomplete detects slash, mention, and skill tokens surgically`() {
        val slash = app.codex.ui.chat.detectActiveAutocompleteToken("/rev")
        assertNotNull(slash)
        assertEquals(app.codex.ui.chat.ComposerAutocompleteKind.Slash, slash!!.kind)
        assertEquals("rev", slash.query)

        val mention = app.codex.ui.chat.detectActiveAutocompleteToken("Please inspect @CodexChat")
        assertNotNull(mention)
        assertEquals(app.codex.ui.chat.ComposerAutocompleteKind.Mention, mention!!.kind)
        assertEquals("CodexChat", mention.query)
        assertEquals("Please inspect", app.codex.ui.chat.replaceTokenInDraft("Please inspect @CodexChat", mention, "").trim())

        val skill = app.codex.ui.chat.detectActiveAutocompleteToken("Run \$android-ui")
        assertNotNull(skill)
        assertEquals(app.codex.ui.chat.ComposerAutocompleteKind.Skill, skill!!.kind)
        assertEquals("android-ui", skill.query)

        // Email address should NOT trigger @ mention autocomplete
        assertNull(app.codex.ui.chat.detectActiveAutocompleteToken("user@example.com"))
    }

    @Test
    fun `mcp config parser and merger retain disabled servers and full upstream RawMcpServerConfig fields`() {
        val rawConfig = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {
              "approval_policy": "on-request",
              "mcp_servers": {
                "filesystem": {
                  "enabled": true,
                  "command": "npx",
                  "args": ["-y", "@modelcontextprotocol/server-filesystem", "/root/my project"],
                  "cwd": "/root/projects",
                  "env": { "NODE_ENV": "production", "TOKEN": "a=b=c" },
                  "startup_timeout_sec": 15,
                  "tool_timeout_sec": 60,
                  "default_tools_approval_mode": "writes",
                  "enabled_tools": ["read_file", "list_dir"],
                  "required": true
                },
                "disabled_remote": {
                  "enabled": false,
                  "url": "https://mcp.example.com/sse",
                  "bearer_token_env_var": "MCP_TOKEN",
                  "http_headers": { "X-Custom": "val-1" },
                  "disabled_tools": ["dangerous_op"],
                  "startup_readiness": "catalog"
                }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val snap = app.codex.ui.settings.parseCodexConfigSnapshot(rawConfig)
        assertEquals(setOf("filesystem", "disabled_remote"), snap.configuredMcpNames)
        val fs = snap.configuredMcpServers["filesystem"]
        assertNotNull(fs)
        assertTrue(fs!!.enabled)
        assertFalse(fs.isRemoteHttp)
        assertEquals("npx", fs.command)
        assertEquals(listOf("-y", "@modelcontextprotocol/server-filesystem", "/root/my project"), fs.args)
        assertEquals("/root/projects", fs.cwd)
        assertEquals("a=b=c", fs.env["TOKEN"])
        assertEquals(15.0, fs.startupTimeoutSec!!, 0.001)
        assertEquals("writes", fs.defaultToolsApprovalMode)
        assertEquals(listOf("read_file", "list_dir"), fs.enabledTools)
        assertTrue(fs.required)

        val remote = snap.configuredMcpServers["disabled_remote"]
        assertNotNull(remote)
        assertFalse(remote!!.enabled)
        assertTrue(remote.isRemoteHttp)
        assertEquals("https://mcp.example.com/sse", remote.url)
        assertEquals("MCP_TOKEN", remote.bearerTokenEnvVar)
        assertEquals("val-1", remote.httpHeaders["X-Custom"])
        assertEquals(listOf("dangerous_op"), remote.disabledTools)
        assertEquals("catalog", remote.startupReadiness)

        // Live server list omits disabled servers; mergeMcpServers MUST preserve them
        val liveOnly = listOf(app.codex.protocol.McpServerStatus(name = "filesystem"))
        val merged = app.codex.ui.settings.mergeMcpServers(liveOnly, snap.configuredMcpServers)
        assertEquals(2, merged.size)
        assertEquals("filesystem", merged[0].name)
        assertTrue(merged[0].isConnected)
        assertEquals("disabled_remote", merged[1].name)
        assertFalse(merged[1].enabled)
        assertNull(merged[1].live)
    }

    @Test
    fun `mcp editor helper parsers handle quoted args and key-value lines safely`() {
        assertEquals(
            listOf("-y", "@scope/pkg", "/root/my folder", "single 'quoted'"),
            app.codex.ui.settings.splitShellArgs("""-y @scope/pkg "/root/my folder" "single 'quoted'""""),
        )
        val parsedEnv = app.codex.ui.settings.parseKeyValueLines(
            """
            # comment line
            API_KEY=sk-123=456
            EMPTY=
            """.trimIndent(),
        )
        assertEquals("sk-123=456", parsedEnv["API_KEY"])
        assertEquals("", parsedEnv["EMPTY"])

        val parsedHeaders = app.codex.ui.settings.parseKeyValueLines(
            "X-Token: abc:def\nAuthorization=Bearer xyz",
            allowColonSeparator = true,
        )
        assertEquals("abc:def", parsedHeaders["X-Token"])
        assertEquals("Bearer xyz", parsedHeaders["Authorization"])
        assertEquals(listOf("read_file", "search"), app.codex.ui.settings.parseCsvList("read_file, search, read_file"))
    }

    @Test
    fun `turn start sandbox policy and permission profile are strictly mutually exclusive`() {
        val (defaultSandbox, defaultPerms) = app.codex.ui.chat.resolveTurnSandboxAndPermissions(
            isRemote = false,
            selectedPermissionProfile = null,
        )
        assertNotNull(defaultSandbox)
        assertNull(defaultPerms)

        val (profileSandbox, profilePerms) = app.codex.ui.chat.resolveTurnSandboxAndPermissions(
            isRemote = false,
            selectedPermissionProfile = ":danger-full-access",
        )
        assertNull("sandboxPolicy must be null when permissions profile is set", profileSandbox)
        assertNotNull("permissions profile payload must be populated", profilePerms)

        val (remoteSandbox, remotePerms) = app.codex.ui.chat.resolveTurnSandboxAndPermissions(
            isRemote = true,
            selectedPermissionProfile = null,
        )
        assertNull(remoteSandbox)
        assertNull(remotePerms)
    }

    @Test
    fun `permission profile labels strip leading colons and activity groups never stay live when idle`() {
        assertFalse(app.codex.ui.chat.formatPermissionProfileLabel(":danger-full-access").startsWith(":"))
        assertEquals("custom-profile", app.codex.ui.chat.formatPermissionProfileLabel(":custom-profile"))

        val staleReasoning = app.codex.protocol.TranscriptItem(
            id = "rs-stale",
            type = app.codex.protocol.ThreadItemType.Reasoning,
            text = "Still marked incomplete in history",
            completed = false,
        )
        val staleCmd = app.codex.protocol.TranscriptItem(
            id = "cmd-stale",
            type = app.codex.protocol.ThreadItemType.CommandExecution,
            command = "ls -la",
            completed = false,
        )
        val idleFeed = app.codex.ui.cards.buildCodexChatFeed(listOf(staleReasoning, staleCmd), turnInFlight = false)
        val group = idleFeed.filterIsInstance<app.codex.ui.cards.ChatFeedEntry.ActivityGroup>().single()
        assertFalse("Activity group must never render live/spinning when turnInFlight=false", group.isLive)

        val activeFeed = app.codex.ui.cards.buildCodexChatFeed(listOf(staleReasoning, staleCmd), turnInFlight = true)
        val liveGroup = activeFeed.filterIsInstance<app.codex.ui.cards.ChatFeedEntry.ActivityGroup>().single()
        assertTrue(liveGroup.isLive)
    }

    @Test
    fun `upstream v0_177_4 config snapshot parses hooks plugins apps skills granular approval shell env and agents`() {
        val rawConfig = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {
              "profile": "fast-work",
              "profiles": {
                "fast-work": { "model": "gpt-5.4", "sandbox_mode": "workspace-write" }
              },
              "developer_instructions": "Prefer concise diffs.",
              "review_model": "gpt-5.4",
              "project_doc_fallback_filenames": ["CLAUDE.md"],
              "project_root_markers": [".git", "settings.gradle.kts"],
              "notify": ["/root/notify.sh", "--sound"],
              "file_opener": "cursor",
              "approval_policy": {
                "granular": {
                  "sandbox_approval": true,
                  "rules": false,
                  "mcp_elicitations": true,
                  "request_permissions": true,
                  "skill_approval": true
                }
              },
              "default_permissions": "dev-safe",
              "permissions": { "dev-safe": {} },
              "sandbox_workspace_write": {
                "network_access": true,
                "writable_roots": ["/tmp/extra"],
                "exclude_slash_tmp": true,
                "exclude_tmpdir_env_var": true
              },
              "shell_environment_policy": {
                "inherit": "all",
                "ignore_default_excludes": true,
                "set": { "FOO": "bar" }
              },
              "agents": {
                "enabled": true,
                "max_concurrent_threads_per_session": 6,
                "max_depth": 3,
                "default_subagent_model": "gpt-5.4-mini",
                "default_subagent_reasoning_effort": "low",
                "interrupt_message": false
              },
              "model_auto_compact_token_limit_scope": "body_after_prefix",
              "responses": { "process_mode": "after_complete_response" },
              "goals": { "max_goal_token_budget": 250000 },
              "history": { "persistence": "save-all", "max_bytes": 5242880 },
              "memories": { "version": "v2", "disable_on_external_context": true },
              "skills": {
                "include_instructions": false,
                "bundled": { "enabled": false },
                "max_context_tokens": 4000
              },
              "mcp_oauth_credentials_store": "file",
              "mcp_optional_startup_grace_ms": 3000,
              "hooks": {
                "PreToolUse": [
                  {
                    "matcher": "Bash",
                    "hooks": [
                      { "type": "command", "command": "echo hi", "async": true, "onFailure": "block", "timeout": 10 }
                    ]
                  }
                ],
                "state": {
                  "user:PreToolUse:0": { "enabled": false }
                }
              },
              "plugins": {
                "_default": { "enabled": false },
                "github@official": { "enabled": true }
              },
              "marketplaces": {
                "official": { "auto_update": true, "source": "openai/codex-plugins", "ref": "main" }
              },
              "apps": {
                "_default": { "enabled": true, "default_tools_approval_mode": "writes", "destructive_enabled": false },
                "slack": { "enabled": false, "default_tools_enabled": false, "open_world_enabled": false, "approvals_reviewer": "auto_review" }
              }
            }
            """.trimIndent(),
        ) as kotlinx.serialization.json.JsonObject

        val snap = app.codex.ui.settings.parseCodexConfigSnapshot(rawConfig)
        assertEquals("fast-work", snap.activeProfile)
        assertEquals("gpt-5.4", snap.profiles["fast-work"]?.model)
        assertEquals("Prefer concise diffs.", snap.developerInstructions)
        assertEquals("gpt-5.4", snap.reviewModel)
        assertEquals(listOf("CLAUDE.md"), snap.projectDocFallbackFilenames)
        assertEquals(listOf(".git", "settings.gradle.kts"), snap.projectRootMarkers)
        assertEquals(listOf("/root/notify.sh", "--sound"), snap.notifyCommand)
        assertEquals("cursor", snap.fileOpener)
        assertEquals("granular", snap.approvalPolicy)
        assertTrue(snap.granularApproval.sandboxApproval)
        assertFalse(snap.granularApproval.rules)
        assertTrue(snap.granularApproval.requestPermissions)
        assertTrue(snap.granularApproval.skillApproval)
        assertEquals("dev-safe", snap.defaultPermissions)
        assertEquals(listOf("/tmp/extra"), snap.sandboxWritableRoots)
        assertTrue(snap.sandboxExcludeSlashTmp)
        assertTrue(snap.sandboxExcludeTmpdirEnvVar)
        assertEquals("all", snap.shellEnvPolicy.inherit)
        assertTrue(snap.shellEnvPolicy.ignoreDefaultExcludes)
        assertEquals("bar", snap.shellEnvPolicy.setVars["FOO"])
        assertEquals(6, snap.agentMaxConcurrentThreads)
        assertEquals(3, snap.agentMaxDepth)
        assertEquals("gpt-5.4-mini", snap.agentDefaultSubagentModel)
        assertEquals("low", snap.agentDefaultSubagentEffort)
        assertFalse(snap.agentInterruptMessage)
        assertEquals("body_after_prefix", snap.autoCompactTokenLimitScope)
        assertEquals("after_complete_response", snap.responsesProcessMode)
        assertEquals(250_000L, snap.maxGoalTokenBudget)
        assertEquals(5_242_880L, snap.historyMaxBytes)
        assertEquals("v2", snap.memoriesVersion)
        assertTrue(snap.memoriesDisableOnExternalContext)
        assertFalse(snap.skillsIncludeInstructions)
        assertFalse(snap.skillsBundledEnabled)
        assertEquals(4000, snap.skillsMaxContextTokens)
        assertEquals("file", snap.mcpOAuthCredentialsStore)
        assertEquals(3000L, snap.mcpOptionalStartupGraceMs)
        assertEquals(1, snap.inlineHooks["PreToolUse"]?.size)
        assertEquals("Bash", snap.inlineHooks["PreToolUse"]?.first()?.matcher)
        assertEquals("block", snap.inlineHooks["PreToolUse"]?.first()?.hooks?.first()?.onFailure)
        assertEquals(false, snap.hookStates["user:PreToolUse:0"]?.enabled)
        assertFalse(snap.pluginsDefaultEnabled)
        assertEquals(true, snap.pluginOverrides["github@official"]?.enabled)
        assertEquals(true, snap.marketplaceOverrides["official"]?.autoUpdate)
        assertEquals("writes", snap.appsDefaultOverride.defaultToolsApprovalMode)
        assertEquals(false, snap.appsDefaultOverride.destructiveEnabled)
        assertEquals(false, snap.appOverrides["slack"]?.enabled)
        assertEquals("auto_review", snap.appOverrides["slack"]?.approvalsReviewer)

        val serialized = app.codex.ui.settings.serializeInlineHookGroups(snap.inlineHooks["PreToolUse"].orEmpty())
        assertEquals(1, serialized.size)
        assertEquals(14, app.codex.ui.settings.UPSTREAM_HOOK_EVENTS.size)
    }

    @Test
    fun `activity group stableKey stays invariant as live steps grow and contentType is populated`() {
        val baseItems = mutableListOf(
            app.codex.protocol.TranscriptItem(
                id = "u-1",
                type = app.codex.protocol.ThreadItemType.UserMessage,
                text = "Refactor rendering",
            ),
            app.codex.protocol.TranscriptItem(
                id = "rs-first",
                type = app.codex.protocol.ThreadItemType.Reasoning,
                text = "Analyzing layout tree",
                completed = true,
            ),
            app.codex.protocol.TranscriptItem(
                id = "cmd-0",
                type = app.codex.protocol.ThreadItemType.CommandExecution,
                command = "ls -la",
                completed = false,
            ),
        )
        val initialFeed = app.codex.ui.cards.buildCodexChatFeed(baseItems, turnInFlight = true)
        val initialGroup = initialFeed.filterIsInstance<app.codex.ui.cards.ChatFeedEntry.ActivityGroup>().single()
        val firstKey = initialGroup.stableKey
        assertEquals("act_rs-first", firstKey)
        assertEquals("activity_group", initialGroup.contentType)

        // Append 15 more process items into the same live group; stableKey MUST NOT change!
        for (i in 1..15) {
            baseItems += app.codex.protocol.TranscriptItem(
                id = "cmd-$i",
                type = app.codex.protocol.ThreadItemType.CommandExecution,
                command = "echo step $i",
                completed = i < 15,
            )
            val feed = app.codex.ui.cards.buildCodexChatFeed(baseItems, turnInFlight = true)
            val group = feed.filterIsInstance<app.codex.ui.cards.ChatFeedEntry.ActivityGroup>().single()
            assertEquals("ActivityGroup key must never change when steps grow", firstKey, group.stableKey)
            assertEquals(2 + i, group.items.size)
        }
    }

    @Test
    fun `codex palette toRenderStyle applies typography scaling and dedicated diff syntax colors`() {
        val palette = CodexPalette.resolve(CodexThemePreset.Codex, isDark = true, amoledPureBlack = false)
        val defaultStyle = palette.toRenderStyle(app.codex.core.render.RenderConfig())
        val largeStyle = palette.toRenderStyle(
            app.codex.core.render.RenderConfig(
                fontScale = 1.2f,
                codeFontScale = 1.15f,
                lineSpacingMultiplier = 1.15f,
                paragraphSpacingDp = 12f,
            ),
        )
        assertEquals(palette.diffAddedFg, defaultStyle.syntax.diffAdded)
        assertEquals(palette.diffRemovedFg, defaultStyle.syntax.diffRemoved)
        assertTrue(largeStyle.bodyFontSize.value > defaultStyle.bodyFontSize.value)
        assertTrue(largeStyle.codeFontSize.value > defaultStyle.codeFontSize.value)
    }
}



