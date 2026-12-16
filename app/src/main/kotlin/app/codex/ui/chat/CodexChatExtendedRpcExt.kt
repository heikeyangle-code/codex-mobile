package app.codex.ui.chat

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.CodexMethods
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.ThreadRecord
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Full upstream `rust-v0.177.4` Thread, Search Session, Environment, Timeline,
 * Sampling, Metadata & Elicitation RPC extensions wired directly into CodexChatController.
 *
 * Keeps `CodexChatController.kt` strictly focused and well under the 600-line ceiling.
 */
data class ThreadTimelineEntry(
    val id: String,
    val label: String,
    val turnId: String?,
    val status: String?,
)

data class EnvironmentSummary(
    val id: String,
    val name: String,
    val status: String,
    val detail: String,
)

private var activeFuzzySessionId: String? = null
private var activeSampleRequestId: String? = null

fun CodexChatController.loadCollaborationModes() {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.models.collaborationModesListTyped() }
            .onSuccess { modes -> updateUi { it.copy(collaborationModes = modes) } }
    }
}

fun CodexChatController.startFuzzySearchSession(roots: List<String>) {
    val client = CodexAppServerHost.shared.client ?: return
    val sid = UUID.randomUUID().toString()
    activeFuzzySessionId = sid
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_START,
                params = buildJsonObject {
                    put("sessionId", sid)
                    put("roots", buildJsonArray { roots.forEach { add(JsonPrimitive(it)) } })
                },
            )
        }
    }
}

fun CodexChatController.updateFuzzySearchSession(query: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val sid = activeFuzzySessionId ?: return
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_UPDATE,
                params = buildJsonObject {
                    put("sessionId", sid)
                    put("query", query)
                },
            )
        }
    }
}

fun CodexChatController.stopFuzzySearchSession() {
    val client = CodexAppServerHost.shared.client ?: return
    val sid = activeFuzzySessionId ?: return
    activeFuzzySessionId = null
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_STOP,
                params = buildJsonObject { put("sessionId", sid) },
            )
        }
    }
}

fun CodexChatController.loadThreadTimeline(
    threadId: String? = session.value.activeThreadId,
    onLoaded: (List<ThreadTimelineEntry>) -> Unit,
) {
    val tid = threadId?.takeIf { it.isNotBlank() } ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.timelineList(tid, limit = 60) }
            .onSuccess { obj ->
                val arr = obj["data"] as? JsonArray ?: obj["entries"] as? JsonArray ?: JsonArray(emptyList())
                val entries = arr.mapIndexedNotNull { idx, el ->
                    val o = el as? JsonObject ?: return@mapIndexedNotNull null
                    val id = o["id"]?.jsonPrimitive?.contentOrNull
                        ?: o["turnId"]?.jsonPrimitive?.contentOrNull
                        ?: "tl_$idx"
                    val label = o["summary"]?.jsonPrimitive?.contentOrNull
                        ?: o["title"]?.jsonPrimitive?.contentOrNull
                        ?: o["preview"]?.jsonPrimitive?.contentOrNull
                        ?: o["type"]?.jsonPrimitive?.contentOrNull
                        ?: id
                    ThreadTimelineEntry(
                        id = id,
                        label = label,
                        turnId = o["turnId"]?.jsonPrimitive?.contentOrNull,
                        status = o["status"]?.jsonPrimitive?.contentOrNull,
                    )
                }
                onLoaded(entries)
            }
            .onFailure { onLoaded(emptyList()) }
    }
}

fun CodexChatController.loadThreadItemsPage(
    threadId: String? = session.value.activeThreadId,
    turnId: String? = null,
    limit: Int = 40,
    onLoaded: (Int) -> Unit = {},
) {
    val tid = threadId?.takeIf { it.isNotBlank() } ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.itemsList(tid, turnId = turnId, limit = limit) }
            .onSuccess { page -> onLoaded(page.data.size) }
            .onFailure { onLoaded(0) }
    }
}

fun CodexChatController.loadConversationSummary(
    threadId: String? = session.value.activeThreadId,
    onLoaded: (String) -> Unit,
) {
    val tid = threadId?.takeIf { it.isNotBlank() } ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val raw = client.rpc.requestRaw(
                method = CodexMethods.GET_CONVERSATION_SUMMARY,
                params = buildJsonObject { put("conversationId", tid) },
            ).jsonObject
            raw["summary"]?.jsonPrimitive?.contentOrNull
                ?: (raw["summary"] as? JsonObject)?.get("preview")?.jsonPrimitive?.contentOrNull
                ?: raw["preview"]?.jsonPrimitive?.contentOrNull
                ?: ""
        }.onSuccess { onLoaded(it) }.onFailure { onLoaded("") }
    }
}

fun CodexChatController.updateThreadProjectMetadata(threadId: String, projectId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.updateMetadata(threadId, projectId = projectId) }
            .onSuccess {
                setStatus(tr("已更新线程项目归属", "Updated thread project assignment"))
                refreshThreads()
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.loadThreadMetadataList(onLoaded: (List<ThreadRecord>) -> Unit) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val raw = client.rpc.requestRaw(
                method = CodexMethods.THREAD_METADATA_LIST,
                params = buildJsonObject { put("limit", 50) },
            ).jsonObject
            val arr = raw["data"] as? JsonArray ?: JsonArray(emptyList())
            arr.mapNotNull { el ->
                runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadRecord.serializer(), el) }.getOrNull()
            }
        }.onSuccess(onLoaded).onFailure { onLoaded(emptyList()) }
    }
}

fun CodexChatController.unsubscribeThread(threadId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.unsubscribe(threadId) }
            .onSuccess {
                setStatus(tr("已取消订阅线程更新", "Unsubscribed from thread updates"))
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.sampleFromThread(prompt: String) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val sampleId = UUID.randomUUID().toString()
    activeSampleRequestId = sampleId
    CodexAppServerHost.shared.updateSession { it.copy(sampleStreamText = "") }
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.THREAD_SAMPLE,
                params = buildJsonObject {
                    put("threadId", tid)
                    put("sampleId", sampleId)
                    put("prompt", prompt)
                },
            )
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.cancelThreadSample() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val sampleId = activeSampleRequestId ?: return
    activeSampleRequestId = null
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.THREAD_SAMPLE_CANCEL,
                params = buildJsonObject {
                    put("threadId", tid)
                    put("sampleId", sampleId)
                },
            )
        }
    }
}

fun CodexChatController.injectContextItems(items: List<JsonElement>) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.THREAD_INJECT_ITEMS,
                params = buildJsonObject {
                    put("threadId", tid)
                    put("items", JsonArray(items))
                },
            )
        }.onSuccess {
            setStatus(tr("已向线程注入上下文条目", "Injected context items into thread"))
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.syncElicitationCounter(increment: Boolean) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val method = if (increment) CodexMethods.THREAD_INCREMENT_ELICITATION else CodexMethods.THREAD_DECREMENT_ELICITATION
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(method = method, params = buildJsonObject { put("threadId", tid) })
        }
    }
}

fun CodexChatController.listAttachmentOwners(onLoaded: (List<String>) -> Unit) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val raw = client.rpc.requestRaw(
                method = CodexMethods.THREAD_ATTACHMENT_OWNER_LIST,
                params = JsonObject(emptyMap()),
            ).jsonObject
            val arr = raw["data"] as? JsonArray ?: raw["owners"] as? JsonArray ?: JsonArray(emptyList())
            arr.mapNotNull { el ->
                (el as? JsonObject)?.get("threadId")?.jsonPrimitive?.contentOrNull
                    ?: runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
            }
        }.onSuccess(onLoaded).onFailure { onLoaded(emptyList()) }
    }
}

fun CodexChatController.loadEnvironmentStatus(onLoaded: (List<EnvironmentSummary>) -> Unit) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val statusRaw = client.rpc.requestRaw(CodexMethods.ENVIRONMENT_STATUS, JsonObject(emptyMap())).jsonObject
            val infoRaw = runCatching {
                client.rpc.requestRaw(CodexMethods.ENVIRONMENT_INFO, JsonObject(emptyMap())).jsonObject
            }.getOrNull()
            val out = mutableListOf<EnvironmentSummary>()
            val envs = statusRaw["environments"] as? JsonArray ?: statusRaw["data"] as? JsonArray
            envs?.forEachIndexed { idx, el ->
                val o = el as? JsonObject ?: return@forEachIndexed
                out += EnvironmentSummary(
                    id = o["id"]?.jsonPrimitive?.contentOrNull ?: "env_$idx",
                    name = o["name"]?.jsonPrimitive?.contentOrNull ?: o["label"]?.jsonPrimitive?.contentOrNull ?: "Environment",
                    status = o["status"]?.jsonPrimitive?.contentOrNull ?: "ready",
                    detail = o["description"]?.jsonPrimitive?.contentOrNull ?: o["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
            if (out.isEmpty() && infoRaw != null) {
                val id = infoRaw["id"]?.jsonPrimitive?.contentOrNull ?: "local"
                val name = infoRaw["name"]?.jsonPrimitive?.contentOrNull ?: tr("本机环境", "Local Environment")
                val st = statusRaw["status"]?.jsonPrimitive?.contentOrNull ?: "connected"
                out += EnvironmentSummary(id = id, name = name, status = st, detail = infoRaw.toString().take(120))
            }
            out
        }.onSuccess(onLoaded).onFailure { onLoaded(emptyList()) }
    }
}

fun CodexChatController.addAndAttachEnvironment(
    name: String,
    target: String,
    attachToActiveThread: Boolean = true,
    onDone: () -> Unit = {},
) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val created = client.rpc.requestRaw(
                method = CodexMethods.ENVIRONMENT_ADD,
                params = buildJsonObject {
                    put("name", name)
                    put("target", target)
                },
            ).jsonObject
            val envId = created["id"]?.jsonPrimitive?.contentOrNull
                ?: (created["environment"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
            val tid = session.value.activeThreadId
            if (attachToActiveThread && !envId.isNullOrBlank() && !tid.isNullOrBlank()) {
                client.rpc.requestRaw(
                    method = CodexMethods.THREAD_ENVIRONMENT_ATTACH,
                    params = buildJsonObject {
                        put("threadId", tid)
                        put("environmentId", envId)
                    },
                )
            }
        }.onSuccess {
            setStatus(tr("已添加并关联运行环境", "Environment added & attached"))
            onDone()
        }.onFailure {
            setError(it.message)
            onDone()
        }
    }
}

fun CodexChatController.attachEnvironmentToThread(environmentId: String) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.rpc.requestRaw(
                method = CodexMethods.THREAD_ENVIRONMENT_ATTACH,
                params = buildJsonObject {
                    put("threadId", tid)
                    put("environmentId", environmentId)
                },
            )
        }.onSuccess {
            setStatus(tr("已将环境关联至当前线程", "Attached environment to active thread"))
        }.onFailure { setError(it.message) }
    }
}
