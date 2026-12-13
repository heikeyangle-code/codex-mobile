package app.codex.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Upstream Codex App Server wire protocol codec (`codex-rs/app-server-protocol/src/rpc.rs`).
 *
 * Unlike strict JSON-RPC 2.0, Codex App Server **neither sends nor expects** the
 * `"jsonrpc": "2.0"` field on wire frames. Server notifications may also include a top-level
 * `"emittedAtMs"` timestamp populated by `app-server/src/outgoing_message.rs`.
 */
@Serializable(with = RequestIdSerializer::class)
sealed interface RequestId {
    data class Number(val value: Long) : RequestId {
        override fun toString(): String = value.toString()
    }

    data class Str(val value: String) : RequestId {
        override fun toString(): String = value
    }
}

object RequestIdSerializer : KSerializer<RequestId> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("app.codex.protocol.RequestId", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: RequestId) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("RequestIdSerializer requires JsonEncoder")
        val prim = when (value) {
            is RequestId.Number -> JsonPrimitive(value.value)
            is RequestId.Str -> JsonPrimitive(value.value)
        }
        jsonEncoder.encodeJsonElement(prim)
    }

    override fun deserialize(decoder: Decoder): RequestId {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("RequestIdSerializer requires JsonDecoder")
        val elem = jsonDecoder.decodeJsonElement()
        val prim = elem as? JsonPrimitive
            ?: error("Expected string or integer RequestId, got $elem")
        if (prim.isString) return RequestId.Str(prim.content)
        val num = prim.longOrNull
            ?: error("Expected integer RequestId, got ${prim.content}")
        return RequestId.Number(num)
    }
}

/**
 * Standard and Codex-specific RPC error codes.
 */
object RpcErrorCodes {
    const val PARSE_ERROR: Long = -32700L
    const val INVALID_REQUEST: Long = -32600L
    const val METHOD_NOT_FOUND: Long = -32601L
    const val INVALID_PARAMS: Long = -32602L
    const val INTERNAL_ERROR: Long = -32603L
    /** App-server backpressure / overload retryable error code. */
    const val SERVER_OVERLOADED: Long = -32001L
}

@Serializable
data class RpcErrorBody(
    val code: Long,
    val message: String,
    val data: JsonElement? = null,
) {
    val isOverloaded: Boolean get() = code == RpcErrorCodes.SERVER_OVERLOADED
}

/**
 * Untagged wire frame union mirroring `codex_app_server_protocol::JSONRPCMessage`.
 */
sealed interface RpcMessage {
    data class Request(
        val id: RequestId,
        val method: String,
        val params: JsonElement? = null,
    ) : RpcMessage

    data class Notification(
        val method: String,
        val params: JsonElement? = null,
        val emittedAtMs: Long? = null,
    ) : RpcMessage

    data class Response(
        val id: RequestId,
        val result: JsonElement,
    ) : RpcMessage

    data class Error(
        val id: RequestId,
        val error: RpcErrorBody,
    ) : RpcMessage
}

/**
 * Exception raised when a Codex App Server RPC returns an [RpcMessage.Error].
 */
class CodexRpcException(
    val code: Long,
    override val message: String,
    val data: JsonElement? = null,
) : RuntimeException("Codex RPC error ($code): $message") {
    val isOverloaded: Boolean get() = code == RpcErrorCodes.SERVER_OVERLOADED
}

object CodexWireCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
    }

    /**
     * Encode an [RpcMessage] into a single-line JSON string **without** `"jsonrpc": "2.0"`.
     */
    fun encode(message: RpcMessage): String {
        val obj: JsonObject = when (message) {
            is RpcMessage.Request -> buildJsonObject {
                put("id", idToPrimitive(message.id))
                put("method", message.method)
                if (message.params != null) put("params", message.params)
            }

            is RpcMessage.Notification -> buildJsonObject {
                put("method", message.method)
                if (message.params != null) put("params", message.params)
                if (message.emittedAtMs != null) put("emittedAtMs", message.emittedAtMs)
            }

            is RpcMessage.Response -> buildJsonObject {
                put("id", idToPrimitive(message.id))
                put("result", message.result)
            }

            is RpcMessage.Error -> buildJsonObject {
                put("id", idToPrimitive(message.id))
                put(
                    "error",
                    buildJsonObject {
                        put("code", message.error.code)
                        put("message", message.error.message)
                        if (message.error.data != null) put("data", message.error.data)
                    },
                )
            }
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    /**
     * Decode a single JSON frame from Codex App Server into an [RpcMessage].
     */
    fun decode(rawLine: String): RpcMessage {
        val obj = json.parseToJsonElement(rawLine.trim()).jsonObject
        val idElem = obj["id"]
        val method = obj["method"]?.jsonPrimitive?.contentOrNull

        if (method != null) {
            val params = obj["params"]
            return if (idElem != null) {
                RpcMessage.Request(
                    id = parseId(idElem),
                    method = method,
                    params = params,
                )
            } else {
                RpcMessage.Notification(
                    method = method,
                    params = params,
                    emittedAtMs = obj["emittedAtMs"]?.jsonPrimitive?.longOrNull,
                )
            }
        }

        val id = parseId(idElem ?: error("RPC response/error frame missing 'id': $rawLine"))
        val errorElem = obj["error"]?.jsonObject
        if (errorElem != null) {
            val code = errorElem["code"]?.jsonPrimitive?.longOrNull ?: RpcErrorCodes.INTERNAL_ERROR
            val message = errorElem["message"]?.jsonPrimitive?.contentOrNull ?: "Unknown RPC error"
            return RpcMessage.Error(
                id = id,
                error = RpcErrorBody(
                    code = code,
                    message = message,
                    data = errorElem["data"],
                ),
            )
        }

        val result = obj["result"] ?: JsonObject(emptyMap())
        return RpcMessage.Response(id = id, result = result)
    }

    private fun idToPrimitive(id: RequestId): JsonPrimitive = when (id) {
        is RequestId.Number -> JsonPrimitive(id.value)
        is RequestId.Str -> JsonPrimitive(id.value)
    }

    private fun parseId(elem: JsonElement): RequestId {
        val prim = elem as? JsonPrimitive
            ?: error("Invalid RequestId element: $elem")
        if (prim.isString) return RequestId.Str(prim.content)
        val num = prim.longOrNull ?: error("Invalid numeric RequestId: $elem")
        return RequestId.Number(num)
    }
}
