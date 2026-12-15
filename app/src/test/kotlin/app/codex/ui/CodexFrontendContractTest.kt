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
}

