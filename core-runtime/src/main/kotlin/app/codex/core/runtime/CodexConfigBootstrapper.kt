package app.codex.core.runtime

import java.io.File

/**
 * Idempotent bootstrapper and surgical TOML updater for `$CODEX_HOME/config.toml`.
 *
 * Enforces Android-specific upstream invariants before `codex app-server` launches:
 *  1. `$CODEX_HOME` directory exists (upstream canonicalizes it on startup).
 *  2. `cli_auth_credentials_store = "file"` is configured in the root table so
 *     ChatGPT OAuth and API key credentials persist cleanly without desktop keyring/D-Bus.
 *  3. Retired `approval_policy = "untrusted"` is migrated to `"on-request"`.
 *  4. User customizations and unknown TOML tables are preserved verbatim.
 */
object CodexConfigBootstrapper {

    const val CONFIG_FILE_NAME = "config.toml"

    private val ROOT_KEY_RE = Regex("""^\s*([A-Za-z0-9_.-]+)\s*=\s*(.*)$""")
    private val TABLE_HEADER_RE = Regex("""^\s*\[([^\]]+)\]\s*$""")

    fun ensureReady(codexHome: File): File {
        codexHome.mkdirs()
        val configFile = File(codexHome, CONFIG_FILE_NAME)
        val existing = if (configFile.isFile) runCatching { configFile.readText() }.getOrDefault("") else ""
        val updated = bootstrapContent(existing)
        if (!configFile.isFile || updated != existing) {
            writeAtomically(configFile, updated)
        }
        return configFile
    }

    /**
     * Pure transformation verified by JVM unit tests: enforces Android-safe defaults
     * without clobbering existing user config.
     */
    fun bootstrapContent(existing: String): String {
        var content = existing.replace("\r\n", "\n")

        // Migrate retired approval_policy values ("untrusted", "on-failure") -> "on-request" in root table.
        content = replaceRootStringIfMatching(
            content = content,
            key = "approval_policy",
            oldValue = "untrusted",
            newValue = "on-request",
        )
        content = replaceRootStringIfMatching(
            content = content,
            key = "approval_policy",
            oldValue = "on-failure",
            newValue = "on-request",
        )

        if (!hasRootKey(content, "cli_auth_credentials_store")) {
            content = upsertRootKey(content, "cli_auth_credentials_store", "\"file\"")
        }
        if (!hasRootKey(content, "approval_policy")) {
            content = upsertRootKey(content, "approval_policy", "\"on-request\"")
        }
        // Rootless Android containers (TAWCROOT/PRoot/Termux) do not support Linux user-namespace
        // bwrap/landlock sandboxing; default to danger-full-access unless explicitly overridden.
        if (!hasRootKey(content, "sandbox_mode")) {
            content = upsertRootKey(content, "sandbox_mode", "\"danger-full-access\"")
        }
        if (!hasRootKey(content, "web_search")) {
            content = upsertRootKey(content, "web_search", "\"live\"")
        }
        // Upstream codex rust-v0.177.4 enables features.code_mode_host by default, which
        // emits a noisy warning when codex-code-mode-host is not shipped alongside codex.
        if (!hasTableKey(content, "features", "code_mode_host")) {
            content = upsertTableKey(content, "features", "code_mode_host", "false")
        }
        if (!hasTableKey(content, "features", "code_mode")) {
            content = upsertTableKey(content, "features", "code_mode", "false")
        }
        if (!hasTableKey(content, "features", "use_linux_sandbox_bwrap")) {
            content = upsertTableKey(content, "features", "use_linux_sandbox_bwrap", "false")
        }
        return if (content.endsWith("\n")) content else "$content\n"
    }

    fun readRootString(codexHome: File, key: String): String? {
        val file = File(codexHome, CONFIG_FILE_NAME)
        if (!file.isFile) return null
        val content = runCatching { file.readText() }.getOrNull() ?: return null
        for (line in content.lineSequence()) {
            if (TABLE_HEADER_RE.matches(line)) return null
            val m = ROOT_KEY_RE.matchEntire(line) ?: continue
            if (m.groupValues[1] == key) {
                return m.groupValues[2].trim().trim('"', '\'')
            }
        }
        return null
    }

    fun hasTableKey(content: String, tableName: String, key: String): Boolean {
        val header = "[$tableName]"
        var inTable = false
        for (line in content.replace("\r\n", "\n").lineSequence()) {
            val trimmed = line.trim()
            if (TABLE_HEADER_RE.matches(line)) {
                inTable = trimmed == header
                continue
            }
            if (!inTable) continue
            val m = ROOT_KEY_RE.matchEntire(line) ?: continue
            if (m.groupValues[1] == key) return true
        }
        return false
    }

    fun upsertRootString(codexHome: File, key: String, value: String) {
        val file = ensureReady(codexHome)
        val existing = runCatching { file.readText() }.getOrDefault("")
        val next = upsertRootKey(existing, key, "\"${escapeTomlString(value)}\"")
        writeAtomically(file, next)
    }

    fun upsertTableString(codexHome: File, tableName: String, key: String, value: String) {
        val file = ensureReady(codexHome)
        val existing = runCatching { file.readText() }.getOrDefault("")
        val next = upsertTableKey(existing, tableName, key, "\"${escapeTomlString(value)}\"")
        writeAtomically(file, next)
    }

    /**
     * Upsert a complete TOML table `[tableName]` (e.g. `model_providers.my_provider`)
     * while leaving all other sections and comments untouched.
     */
    fun upsertManagedTable(
        existing: String,
        tableName: String,
        entries: List<Pair<String, String>>,
    ): String {
        val lines = existing.replace("\r\n", "\n").lines().toMutableList()
        val headerTarget = "[$tableName]"
        val startIdx = lines.indexOfFirst { it.trim() == headerTarget }
        val renderedBlock = buildList {
            add(headerTarget)
            for ((k, rawVal) in entries) {
                add("$k = $rawVal")
            }
        }
        if (startIdx >= 0) {
            var endIdx = startIdx + 1
            while (endIdx < lines.size && !TABLE_HEADER_RE.matches(lines[endIdx])) {
                endIdx++
            }
            val before = lines.subList(0, startIdx)
            val after = lines.subList(endIdx, lines.size)
            val combined = buildList {
                addAll(before)
                addAll(renderedBlock)
                if (after.isNotEmpty() && after.first().isNotBlank()) add("")
                addAll(after)
            }
            return combined.joinToString("\n").trimEnd() + "\n"
        }

        val trimmed = existing.replace("\r\n", "\n").trimEnd()
        return buildString {
            if (trimmed.isNotEmpty()) {
                append(trimmed)
                append("\n\n")
            }
            append(renderedBlock.joinToString("\n"))
            append('\n')
        }
    }

    fun removeManagedTable(existing: String, tableName: String): String {
        val lines = existing.replace("\r\n", "\n").lines()
        val headerTarget = "[$tableName]"
        val startIdx = lines.indexOfFirst { it.trim() == headerTarget }
        if (startIdx < 0) return existing
        var endIdx = startIdx + 1
        while (endIdx < lines.size && !TABLE_HEADER_RE.matches(lines[endIdx])) {
            endIdx++
        }
        val kept = lines.subList(0, startIdx) + lines.subList(endIdx, lines.size)
        return kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trimEnd() + "\n"
    }

    fun hasRootKey(content: String, key: String): Boolean {
        for (line in content.lineSequence()) {
            if (TABLE_HEADER_RE.matches(line)) return false
            val m = ROOT_KEY_RE.matchEntire(line) ?: continue
            if (m.groupValues[1] == key) return true
        }
        return false
    }

    fun upsertRootKey(content: String, key: String, rawValue: String): String {
        val lines = content.replace("\r\n", "\n").lines().toMutableList()
        var firstTableIdx = lines.size
        for (i in lines.indices) {
            val line = lines[i]
            if (TABLE_HEADER_RE.matches(line)) {
                firstTableIdx = i
                break
            }
            val m = ROOT_KEY_RE.matchEntire(line) ?: continue
            if (m.groupValues[1] == key) {
                lines[i] = "$key = $rawValue"
                return lines.joinToString("\n").trimEnd() + "\n"
            }
        }
        // Insert just before the first table header (or at end of root block).
        var insertAt = firstTableIdx
        while (insertAt > 0 && lines[insertAt - 1].isBlank()) {
            insertAt--
        }
        lines.add(insertAt, "$key = $rawValue")
        if (insertAt + 1 < lines.size && TABLE_HEADER_RE.matches(lines[insertAt + 1])) {
            lines.add(insertAt + 1, "")
        }
        return lines.joinToString("\n").trimEnd() + "\n"
    }

    fun upsertTableKey(content: String, tableName: String, key: String, rawValue: String): String {
        val lines = content.replace("\r\n", "\n").lines().toMutableList()
        val header = "[$tableName]"
        val startIdx = lines.indexOfFirst { it.trim() == header }
        if (startIdx < 0) {
            return upsertManagedTable(content, tableName, listOf(key to rawValue))
        }
        var endIdx = startIdx + 1
        while (endIdx < lines.size && !TABLE_HEADER_RE.matches(lines[endIdx])) {
            val m = ROOT_KEY_RE.matchEntire(lines[endIdx])
            if (m != null && m.groupValues[1] == key) {
                lines[endIdx] = "$key = $rawValue"
                return lines.joinToString("\n").trimEnd() + "\n"
            }
            endIdx++
        }
        var insertAt = endIdx
        while (insertAt > startIdx + 1 && lines[insertAt - 1].isBlank()) {
            insertAt--
        }
        lines.add(insertAt, "$key = $rawValue")
        return lines.joinToString("\n").trimEnd() + "\n"
    }

    private fun replaceRootStringIfMatching(
        content: String,
        key: String,
        oldValue: String,
        newValue: String,
    ): String {
        val lines = content.lines().toMutableList()
        for (i in lines.indices) {
            if (TABLE_HEADER_RE.matches(lines[i])) break
            val m = ROOT_KEY_RE.matchEntire(lines[i]) ?: continue
            if (m.groupValues[1] == key) {
                val rhs = m.groupValues[2].trim().trim('"', '\'')
                if (rhs == oldValue) {
                    lines[i] = "$key = \"$newValue\""
                }
                break
            }
        }
        return lines.joinToString("\n")
    }

    fun escapeTomlString(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun writeAtomically(file: File, content: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(file)) {
            file.writeText(content)
            tmp.delete()
        }
    }
}
