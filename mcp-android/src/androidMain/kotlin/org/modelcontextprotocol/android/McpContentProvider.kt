package org.modelcontextprotocol.android

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Base class for an app that wants to expose MCP tools to on-device agents.
 *
 * Subclass it, build a [Server] with the official Kotlin SDK, decide who may call you, and declare
 * it in your manifest — that is the whole integration. No socket, no port, no foreground service:
 * the system starts this process when an agent calls and reclaims it when idle.
 *
 * ```kotlin
 * class MyMcpProvider : McpContentProvider() {
 *
 *     override fun createServer(): Server = Server(
 *         serverInfo = Implementation(name = "my-app", version = "1.0.0"),
 *         options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(null))),
 *     ).apply {
 *         addTool(name = "add_todo", description = "Add a todo item", inputSchema = schema) { request ->
 *             CallToolResult(content = listOf(TextContent("Added")))
 *         }
 *     }
 *
 *     override fun isCallerAllowed(callingPackages: List<String>): Boolean =
 *         callingPackages.any { it in userApprovedAgents }
 * }
 * ```
 *
 * ```xml
 * <provider
 *     android:name=".MyMcpProvider"
 *     android:authorities="${applicationId}.mcp"
 *     android:exported="true">
 *     <intent-filter>
 *         <action android:name="org.modelcontextprotocol.android.action.MCP_PROVIDER" />
 *     </intent-filter>
 * </provider>
 * ```
 *
 * ### Sessions
 *
 * MCP is stateful — `initialize` negotiates capabilities that later calls depend on — but `call()`
 * is not. One [io.modelcontextprotocol.kotlin.sdk.server.ServerSession] is therefore kept per
 * (caller uid, [McpProviderContract.KEY_SESSION_ID]) pair, created on first contact, so an agent
 * handshakes once and reuses the session for every later call.
 *
 * Keying on the client's session id rather than on its package is what lets one app hold two
 * independent connections, and lets an app reconnect: both cases send a fresh `initialize`, which a
 * session that already completed its handshake would reject.
 *
 * Sessions are released when the client sends [McpProviderContract.METHOD_CLOSE_SESSION], and
 * otherwise expire after [sessionIdleTimeout] — a caller can always be killed before it gets to say
 * goodbye. [maxConcurrentSessions] bounds the map so a buggy or hostile caller cannot grow it
 * without limit by minting a new id per request.
 *
 * ### Threading
 *
 * [call] runs on a binder thread and blocks it for the duration of the exchange, which is the
 * correct semantics for a synchronous IPC entry point but does mean a slow tool consumes one of the
 * process's 16 binder threads. Keep handlers fast; for genuinely long work return a handle from the
 * first call and let the agent poll for the result.
 */
public abstract class McpContentProvider : ContentProvider() {

    /**
     * Builds the [Server] backing this provider. Called once, lazily, on first use.
     *
     * Register tools, prompts and resources here as you would for any other MCP server.
     */
    protected abstract fun createServer(): Server

    /**
     * Whether a caller may talk to this server.
     *
     * [callingPackages] are the packages sharing the calling UID, resolved from
     * [Binder.getCallingUid] — trustworthy, unlike anything the caller could put in the Bundle.
     * Usually one entry; more than one means the apps share a signature-verified `sharedUserId`.
     *
     * There is deliberately no default. Exposing an app's capabilities to any process that asks is
     * never the right answer, and a manifest `android:permission` can't express "this agent,
     * because the user picked it" — see [McpProviderContract.PERMISSION_ACCESS_MCP]. Back this with
     * whatever consent your app already has: a settings screen, a one-time prompt, a signature check.
     */
    protected abstract fun isCallerAllowed(callingPackages: List<String>): Boolean

    /**
     * How long a single exchange may take before the binder thread is released and the caller gets
     * an error. Override for servers with genuinely slow tools, but see the threading note above.
     */
    protected open val exchangeTimeout: Duration get() = 30.seconds

    /**
     * How long a session survives without traffic before it is closed.
     *
     * The backstop for clients that never send [McpProviderContract.METHOD_CLOSE_SESSION] because
     * they crashed or were killed. Long enough that a user pausing mid-conversation doesn't lose
     * their session; short enough that dead ones don't accumulate.
     */
    protected open val sessionIdleTimeout: Duration get() = 10.minutes

    /**
     * Upper bound on live sessions, past which the least recently used is closed.
     *
     * A caller that mints a new session id per request would otherwise grow the map forever, and
     * this process is not one an agent app should be able to bloat at will.
     */
    protected open val maxConcurrentSessions: Int get() = 16

    private val server: Server by lazy { createServer() }
    private val sessionLock = Mutex()

    /** Keyed by [sessionKey]; access only under [sessionLock]. */
    private val sessions = mutableMapOf<String, McpSession>()

    private class McpSession(
        val transport: McpContentProviderServerTransport,
        var lastUsedNanos: Long,
    )

    final override fun onCreate(): Boolean = true

    final override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        return when (method) {
            McpProviderContract.METHOD_EXCHANGE -> exchange(extras)
            McpProviderContract.METHOD_CLOSE_SESSION -> closeSession(extras)
            else -> null
        }
    }

    private fun closeSession(extras: Bundle?): Bundle? {
        val callerUid = Binder.getCallingUid()
        val sessionId = extras?.getString(McpProviderContract.KEY_SESSION_ID) ?: return null
        runBlocking {
            sessionLock.withLock {
                // Scoped by uid, so one app cannot close another's session by guessing its id.
                sessions.remove(sessionKey(callerUid, sessionId))?.transport?.close()
            }
        }
        return null
    }

    private fun exchange(extras: Bundle?): Bundle? {
        if (extras == null) return errorBundle("Missing request extras")

        val callerUid = Binder.getCallingUid()
        val callingPackages = context?.packageManager
            ?.getPackagesForUid(callerUid)
            ?.toList()
            .orEmpty()

        if (!isCallerAllowed(callingPackages)) {
            return errorBundle("Caller not authorized: ${callingPackages.ifEmpty { listOf("uid $callerUid") }}")
        }

        val clientVersion = extras.getInt(
            McpProviderContract.KEY_PROTOCOL_VERSION,
            McpProviderContract.PROTOCOL_VERSION,
        )
        if (clientVersion > McpProviderContract.PROTOCOL_VERSION) {
            return errorBundle(
                "Unsupported protocol version $clientVersion, this provider speaks " +
                    "${McpProviderContract.PROTOCOL_VERSION}",
            )
        }

        val frame = extras.getString(McpProviderContract.KEY_MESSAGE)
            ?: return errorBundle("Missing '${McpProviderContract.KEY_MESSAGE}' extra")

        val frameBytes = frame.encodeToByteArray().size
        if (frameBytes > McpProviderContract.MAX_MESSAGE_BYTES) {
            return errorBundle(
                "Request is $frameBytes bytes, over the ${McpProviderContract.MAX_MESSAGE_BYTES} byte limit",
            )
        }

        val sessionId = extras.getString(McpProviderContract.KEY_SESSION_ID)
            ?: return errorBundle("Missing '${McpProviderContract.KEY_SESSION_ID}' extra")
        val sessionKey = sessionKey(callerUid, sessionId)

        return try {
            // Blocking is correct here: call() is a synchronous binder entry point and the caller
            // is already parked waiting for this reply.
            runBlocking {
                val transport = sessionLock.withLock {
                    evictStaleSessions()
                    val session = sessions.getOrPut(sessionKey) {
                        McpSession(
                            transport = McpContentProviderServerTransport()
                                .also { server.createSession(it) },
                            lastUsedNanos = System.nanoTime(),
                        )
                    }
                    session.lastUsedNanos = System.nanoTime()
                    session.transport
                }
                val response = transport.exchange(frame, exchangeTimeout)
                    ?: return@runBlocking null

                val responseBytes = response.encodeToByteArray().size
                if (responseBytes > McpProviderContract.MAX_MESSAGE_BYTES) {
                    errorBundle(
                        "Response is $responseBytes bytes, over the " +
                            "${McpProviderContract.MAX_MESSAGE_BYTES} byte limit",
                    )
                } else {
                    Bundle().apply { putString(McpProviderContract.KEY_MESSAGE, response) }
                }
            }
        } catch (e: Exception) {
            // Never let an exception cross the binder boundary: the client would see an opaque
            // RuntimeException with none of this context.
            errorBundle("MCP exchange failed: ${e::class.simpleName}: ${e.message}")
        }
    }

    /**
     * Scoped by uid rather than package name: the uid is what the kernel vouches for, and a caller
     * with several packages sharing a uid would otherwise get a different session depending on
     * which name [android.content.pm.PackageManager.getPackagesForUid] happened to list first.
     */
    private fun sessionKey(callerUid: Int, sessionId: String): String = "$callerUid/$sessionId"

    /** Call under [sessionLock]. */
    private suspend fun evictStaleSessions() {
        val now = System.nanoTime()
        val idleNanos = sessionIdleTimeout.inWholeNanoseconds
        val expired = sessions.entries.filter { now - it.value.lastUsedNanos > idleNanos }
        expired.forEach { (key, session) ->
            sessions.remove(key)
            session.transport.close()
        }

        // Only after expiry, so a full map of live sessions is what triggers this rather than a
        // full map of abandoned ones.
        while (sessions.size >= maxConcurrentSessions) {
            val oldest = sessions.minByOrNull { it.value.lastUsedNanos } ?: break
            sessions.remove(oldest.key)
            oldest.value.transport.close()
        }
    }

    final override fun shutdown() {
        runBlocking {
            sessionLock.withLock {
                sessions.values.forEach { it.transport.close() }
                sessions.clear()
            }
        }
        super.shutdown()
    }

    private fun errorBundle(message: String): Bundle =
        Bundle().apply { putString(McpProviderContract.KEY_ERROR, message) }

    final override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    final override fun getType(uri: Uri): String? = null

    final override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("MCP providers only support call()")

    final override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("MCP providers only support call()")

    final override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("MCP providers only support call()")
}
