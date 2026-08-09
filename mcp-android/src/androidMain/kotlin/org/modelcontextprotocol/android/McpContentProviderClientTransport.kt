package org.modelcontextprotocol.android

import android.content.ContentProviderClient
import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.github.oshai.kotlinlogging.KLogger
import io.github.oshai.kotlinlogging.KotlinLogging
import io.modelcontextprotocol.kotlin.sdk.shared.AbstractClientTransport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Client half of [McpProviderContract]: an MCP [io.modelcontextprotocol.kotlin.sdk.shared.Transport]
 * that carries JSON-RPC frames over [android.content.ContentResolver.call].
 *
 * Plugs into the official Kotlin SDK exactly like the HTTP transports do:
 *
 * ```kotlin
 * val client = Client(Implementation("my-agent", "1.0"))
 * client.connect(McpContentProviderClientTransport(context, "com.example.app.mcp"))
 * val tools = client.listTools()
 * ```
 *
 * `call()` is request/response, which maps cleanly onto
 * [AbstractClientTransport.performSend]: send the frame, get the reply on the same binder round
 * trip, hand it straight back to the SDK. There is no reader loop and no background coroutine —
 * when nobody is calling, nothing is running in either process.
 */
public class McpContentProviderClientTransport(
    context: Context,
    private val authority: String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AbstractClientTransport() {

    override val logger: KLogger = KotlinLogging.logger {}

    private val appContext: Context = context.applicationContext
    private val uri: Uri = Uri.parse("content://$authority")

    /**
     * Names this connection's MCP session on the far side, the way `Mcp-Session-Id` does for the
     * Streamable HTTP transport.
     *
     * One per transport instance, not per app: a second [Client] in this process, or this one
     * reconnecting, is a distinct MCP session and must not land on the first one's completed
     * handshake.
     */
    private val sessionId: String = UUID.randomUUID().toString()

    /**
     * Held for the lifetime of the session so a burst of calls doesn't repeatedly start and stop
     * the provider process.
     *
     * Deliberately the *unstable* variant: with a stable reference, a crash in the provider app
     * takes this process down with it. An agent talking to third-party providers must not hand
     * them that power.
     */
    private var providerClient: ContentProviderClient? = null

    override suspend fun initialize() {
        val client = withContext(dispatcher) {
            appContext.contentResolver.acquireUnstableContentProviderClient(uri)
        } ?: error(
            "No MCP ContentProvider with authority '$authority'. The app may not be installed, " +
                "the provider may not be exported, or this app may be missing the <queries> " +
                "declaration needed to see it on Android 11+.",
        )
        providerClient = client
        logger.debug { "Acquired MCP provider client for $authority" }
    }

    override suspend fun performSend(message: JSONRPCMessage, options: TransportSendOptions?) {
        val client = providerClient ?: error("Transport is not initialized")
        val payload = McpJson.encodeToString(message)
        val payloadBytes = payload.encodeToByteArray().size
        require(payloadBytes <= McpProviderContract.MAX_MESSAGE_BYTES) {
            "MCP message is $payloadBytes bytes, over the " +
                "${McpProviderContract.MAX_MESSAGE_BYTES} byte limit for a binder transaction"
        }

        val request = Bundle().apply {
            putInt(McpProviderContract.KEY_PROTOCOL_VERSION, McpProviderContract.PROTOCOL_VERSION)
            putString(McpProviderContract.KEY_SESSION_ID, sessionId)
            putString(McpProviderContract.KEY_MESSAGE, payload)
        }

        val reply = withContext(dispatcher) {
            client.call(McpProviderContract.METHOD_EXCHANGE, null, request)
        }
        // A null Bundle is the normal answer to a notification, which has no response by design.
        ?: return

        reply.getString(McpProviderContract.KEY_ERROR)?.let { transportError ->
            error("MCP provider '$authority' rejected the request: $transportError")
        }

        val responseFrame = reply.getString(McpProviderContract.KEY_MESSAGE) ?: return
        _onMessage(McpJson.decodeFromString<JSONRPCMessage>(responseFrame))
    }

    override suspend fun closeResources() {
        val client = providerClient ?: return
        providerClient = null
        withContext(dispatcher) {
            // Courtesy, not a guarantee — this process can be killed without ever getting here, so
            // the server evicts idle sessions regardless. Failure to release is not worth
            // propagating out of close().
            runCatching {
                val request = Bundle().apply {
                    putString(McpProviderContract.KEY_SESSION_ID, sessionId)
                }
                client.call(McpProviderContract.METHOD_CLOSE_SESSION, null, request)
            }.onFailure { logger.debug(it) { "Could not release MCP session on $authority" } }
            client.close()
        }
    }
}
