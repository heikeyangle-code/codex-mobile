package app.codex.core.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CodexConfigBootstrapperTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun bootstrapsMissingConfigWithFileCredentialsStoreAndOnRequestApproval() {
        val home = tmp.newFolder("codex_home")
        val config = CodexConfigBootstrapper.ensureReady(home)
        val text = config.readText()
        assertTrue(text.contains("""cli_auth_credentials_store = "file""""))
        assertTrue(text.contains("""approval_policy = "on-request""""))
        assertTrue(text.contains("""sandbox_mode = "danger-full-access""""))
        assertTrue(text.contains("""use_linux_sandbox_bwrap = false"""))
    }

    @Test
    fun migratesRetiredUntrustedApprovalWithoutClobberingUserSettings() {
        val original = """
            model = "gpt-5.4"
            approval_policy = "untrusted"
            sandbox_mode = "workspace-write"

            [tui]
            theme = "davinci"
        """.trimIndent()

        val result = CodexConfigBootstrapper.bootstrapContent(original)
        assertTrue(result.contains("""model = "gpt-5.4""""))
        assertTrue(result.contains("""approval_policy = "on-request""""))
        assertFalse(result.contains("""approval_policy = "untrusted""""))
        assertTrue(result.contains("""sandbox_mode = "workspace-write""""))
        assertTrue(result.contains("""cli_auth_credentials_store = "file""""))
        assertTrue(result.contains("""[tui]"""))
        assertTrue(result.contains("""theme = "davinci""""))
    }

    @Test
    fun migratesRetiredOnFailureApprovalToOnRequest() {
        val original = """
            approval_policy = "on-failure"
        """.trimIndent()
        val result = CodexConfigBootstrapper.bootstrapContent(original)
        assertTrue(result.contains("""approval_policy = "on-request""""))
        assertFalse(result.contains("""approval_policy = "on-failure""""))
    }

    @Test
    fun upsertsAndRemovesManagedProviderTablesSurgically() {
        val base = """
            model = "gpt-5.4"
            cli_auth_credentials_store = "file"

            [tui]
            theme = "codex"
        """.trimIndent()

        val withProvider = CodexConfigBootstrapper.upsertManagedTable(
            existing = base,
            tableName = "model_providers.anthropic_gw",
            entries = listOf(
                "name" to "\"Anthropic (Gateway)\"",
                "base_url" to "\"http://127.0.0.1:41901/v1\"",
                "wire_api" to "\"responses\"",
            ),
        )
        assertTrue(withProvider.contains("[model_providers.anthropic_gw]"))
        assertTrue(withProvider.contains("""wire_api = "responses""""))
        assertTrue(withProvider.contains("[tui]"))

        val removed = CodexConfigBootstrapper.removeManagedTable(withProvider, "model_providers.anthropic_gw")
        assertFalse(removed.contains("[model_providers.anthropic_gw]"))
        assertTrue(removed.contains("[tui]"))
        assertTrue(removed.contains("""theme = "codex""""))
    }

    @Test
    fun upsertsTuiThemeWithoutDuplicatingTable() {
        val base = "[tui]\ntheme = \"codex\"\n"
        val updated = CodexConfigBootstrapper.upsertTableKey(base, "tui", "theme", "\"catppuccin-mocha\"")
        assertEquals(1, updated.split("[tui]").size - 1)
        assertTrue(updated.contains("""theme = "catppuccin-mocha""""))
    }
}
