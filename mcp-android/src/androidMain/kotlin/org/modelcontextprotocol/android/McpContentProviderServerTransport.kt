package org.modelcontextprotocol.android

import io.modelcontextprotocol.kotlin.sdk.shared.AbstractTransport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

/**
 * Server half of [McpProviderContract]: adapts the SDK's streaming
 * [io.modelcontextprotocol.kotlin.sdk.shared.Transport] onto a request/response `call()`.
 *
 * The SDK expects to push messages whenever it likes; `call()` gives us exactly one reply per
 * request. [exchange] bridges the two by parking the calling binder thread on a
 * [CompletableDeferred] keyed by the JSON-RPC `id`, which [send] completes when the server emits
 * the matching response.
 *
 * Ids are read from the raw JSON rather than from the SDK's sealed message types on purpose — a
 * transport should be a dumb pipe, and this way the correlation logic can't drift as the SDK's type
 * hierarchy evolves.
 */
internal class McpContentProviderServerTransport : AbstractTransport() {

    private val pending = ConcurrentHashMap<String, CompletableDeferred<String>>()

    override suspend fun start() {
        // Nothing to start: the binder thread in exchange() drives everything.
    }

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) {
        val frame = McpJson.encodeToString(message)
        val id = frame.jsonRpcId()
        if (id == null) {
            // A server-initiated notification. call() has no channel to deliver it on, so it is
            // dropped — see the "request/response only" limit in McpProviderContract.
            return
        }
        pending.remove(id)?.complete(frame)
    }

    override suspend fun close() {
        pending.values.forEach { it.cancel() }
        pending.clear()
        invokeOnCloseCallback()
    }

    /**
     * Feeds one client frame into the server and returns its reply, or null when the frame was a
     * notification and no reply is expected.
     */
    suspend fun exchange(frame: String, timeout: Duration): String? {
        val message = McpJson.decodeFromString<JSONRPCMessage>(frame)
        val id = frame.jsonRpcId()

        if (id == null) {
            _onMessage(message)
            return null
        }

        val deferred = CompletableDeferred<String>()
        pending[id] = deferred
        return try {
            _onMessage(message)
            withTimeout(timeout) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }
}

/**
 * The `id` of a JSON-RPC frame as a map key, or null when absent (i.e. a notification).
 *
 * Kept as the raw [JsonElement] text so that `1` and `"1"` — legal but distinct ids — never collide.
 */
private fun String.jsonRpcId(): String? =
    runCatching { McpJson.parseToJsonElement(this).jsonObject["id"]?.toString() }.getOrNull()
