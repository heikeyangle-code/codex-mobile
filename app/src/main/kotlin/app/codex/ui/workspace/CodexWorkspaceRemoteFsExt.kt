package app.codex.ui.workspace

import android.util.Base64
import app.codex.core.i18n.tr
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.launch
import java.io.File

/**
 * Mode B/C remote filesystem RPC helpers (`fs/readDirectory`, `fs/readFile`, `fs/writeFile`,
 * `fs/createDirectory`, `fs/remove`, `fs/getMetadata`) for [CodexWorkspaceController].
 */
internal fun CodexWorkspaceController.browseRemoteDir(guestDir: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val cleanDir = guestDir.ifBlank { "/" }
    updateState {
        it.copy(
            loading = true,
            selectedFile = null,
            selectedFileIsImage = false,
            zipEntries = emptyList(),
            errorMessage = null,
        )
    }
    controllerScope.launch {
        runCatching { client.workspace.readDirectory(cleanDir) }
            .onSuccess { items ->
                val mapped = items
                    .sortedWith(compareByDescending<app.codex.protocol.FsDirectoryEntry> { it.isDirectory }.thenBy { it.fileName.lowercase() })
                    .map { e ->
                        val full = if (cleanDir == "/") "/${e.fileName}" else "${cleanDir.trimEnd('/')}/${e.fileName}"
                        CodexWorkspaceController.FileEntry(
                            name = e.fileName,
                            hostFile = File(full),
                            guestPath = full,
                            isDirectory = e.isDirectory,
                            sizeBytes = 0L,
                            isRemote = true,
                        )
                    }
                updateState { it.copy(currentGuestDir = cleanDir, entries = mapped, loading = false) }
            }
            .onFailure { err ->
                updateState { it.copy(loading = false, errorMessage = err.message) }
            }
    }
}

internal fun CodexWorkspaceController.openRemoteFile(
    entry: CodexWorkspaceController.FileEntry,
    lineNumber: Int? = null,
) {
    val client = CodexAppServerHost.shared.client ?: return
    updateState { it.copy(loading = true, highlightLineNumber = lineNumber, errorMessage = null) }
    controllerScope.launch {
        runCatching { client.workspace.readFile(entry.guestPath) }
            .onSuccess { b64 ->
                val decoded = runCatching { String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8) }
                    .getOrDefault(b64)
                updateState {
                    it.copy(
                        selectedFile = entry,
                        selectedFileContent = decoded,
                        selectedFileIsImage = false,
                        zipEntries = emptyList(),
                        loading = false,
                    )
                }
            }
            .onFailure { err ->
                updateState { it.copy(loading = false, errorMessage = err.message) }
            }
    }
}

internal fun CodexWorkspaceController.saveRemoteFile(entry: CodexWorkspaceController.FileEntry, content: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        runCatching { client.workspace.writeFile(entry.guestPath, b64) }
            .onSuccess {
                updateState {
                    it.copy(
                        selectedFileContent = content,
                        statusMessage = tr("已保存远程文件 ${entry.name}", "Saved remote ${entry.name}"),
                    )
                }
            }
            .onFailure { err -> updateState { it.copy(errorMessage = err.message) } }
    }
}

internal fun CodexWorkspaceController.createRemoteEntry(name: String, isDir: Boolean) {
    val client = CodexAppServerHost.shared.client ?: return
    val base = state.value.currentGuestDir.ifBlank { "/" }.trimEnd('/')
    val full = "$base/$name"
    controllerScope.launch {
        runCatching {
            if (isDir) client.workspace.createDirectory(full, recursive = true)
            else client.workspace.writeFile(full, "")
        }.onSuccess {
            updateState {
                it.copy(
                    statusMessage = if (isDir) tr("已创建目录 $name", "Created folder $name")
                    else tr("已创建文件 $name", "Created file $name"),
                )
            }
            browseRemoteDir(state.value.currentGuestDir)
        }.onFailure { err -> updateState { it.copy(errorMessage = err.message) } }
    }
}

internal fun CodexWorkspaceController.deleteRemoteEntry(entry: CodexWorkspaceController.FileEntry) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workspace.remove(entry.guestPath, recursive = entry.isDirectory, force = true) }
            .onSuccess {
                updateState { it.copy(statusMessage = tr("已删除 ${entry.name}", "Deleted ${entry.name}")) }
                browseRemoteDir(state.value.currentGuestDir)
            }
            .onFailure { err -> updateState { it.copy(errorMessage = err.message) } }
    }
}

internal fun CodexWorkspaceController.inspectFileMetadata(
    guestPath: String,
    onResult: (String) -> Unit,
) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val raw = client.rpc.requestRaw(
                method = app.codex.protocol.CodexMethods.FS_GET_METADATA,
                params = kotlinx.serialization.json.buildJsonObject {
                    put("path", kotlinx.serialization.json.JsonPrimitive(guestPath))
                },
            )
            raw.toString()
        }.onSuccess { info ->
            updateState { it.copy(statusMessage = tr("元数据：$info", "Metadata: $info")) }
            onResult(info)
        }.onFailure { err ->
            updateState { it.copy(errorMessage = err.message) }
        }
    }
}

internal fun CodexWorkspaceController.createUniqueWorkspaceFolder(prefix: String = "workspace") {
    val client = CodexAppServerHost.shared.client ?: return
    val base = state.value.currentGuestDir.ifBlank { "/root/projects/default" }
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = app.codex.protocol.CodexMethods.FS_CREATE_UNIQUE_DIRECTORY,
                params = kotlinx.serialization.json.buildJsonObject {
                    put("parentPath", kotlinx.serialization.json.JsonPrimitive(base))
                    put("prefix", kotlinx.serialization.json.JsonPrimitive(prefix))
                },
            )
        }.onSuccess {
            updateState { it.copy(statusMessage = tr("已创建唯一子目录", "Created unique folder")) }
            browseRemoteDir(base)
        }.onFailure { err ->
            updateState { it.copy(errorMessage = err.message) }
        }
    }
}

internal fun CodexWorkspaceController.openLocalFile(
    entry: CodexWorkspaceController.FileEntry,
    lineNumber: Int? = null,
) {
    updateState { it.copy(loading = true, highlightLineNumber = lineNumber, errorMessage = null) }
    controllerScope.launch {
        val lower = entry.name.lowercase()
        val isImage = lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
        if (isImage) {
            updateState {
                it.copy(
                    selectedFile = entry,
                    selectedFileContent = "",
                    selectedFileIsImage = true,
                    zipEntries = emptyList(),
                    loading = false,
                )
            }
            return@launch
        }
        val isZip = lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk")
        if (isZip) {
            val entries = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    java.util.zip.ZipFile(entry.hostFile).use { zf ->
                        zf.entries().asSequence().take(200).map { e ->
                            val kb = (e.size / 1024L).coerceAtLeast(0L)
                            "${e.name}  (${kb} KB)"
                        }.toList()
                    }
                }.getOrDefault(emptyList())
            }
            updateState {
                it.copy(
                    selectedFile = entry,
                    selectedFileContent = "",
                    selectedFileIsImage = false,
                    zipEntries = entries,
                    loading = false,
                )
            }
            return@launch
        }
        val content = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                if (entry.sizeBytes > 512 * 1024L) {
                    tr("文件大于 512 KB，仅展示前 128 KB。\n\n", "File exceeds 512 KB; showing first 128 KB.\n\n") +
                        entry.hostFile.inputStream().use { inp ->
                            val buf = ByteArray(128 * 1024)
                            val n = inp.read(buf)
                            if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
                        }
                } else {
                    entry.hostFile.readText(Charsets.UTF_8)
                }
            }.getOrElse { err ->
                tr("无法读取文件：${err.message}", "Failed to read file: ${err.message}")
            }
        }
        updateState {
            it.copy(
                selectedFile = entry,
                selectedFileContent = content,
                selectedFileIsImage = false,
                zipEntries = emptyList(),
                loading = false,
            )
        }
    }
}
