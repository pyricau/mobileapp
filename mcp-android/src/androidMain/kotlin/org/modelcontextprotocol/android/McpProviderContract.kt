package org.modelcontextprotocol.android

/**
 * Wire contract for **MCP over Android ContentProvider** — a local, cross-app MCP transport.
 *
 * The problem it solves: on Android, an app that wants to expose MCP tools to an on-device agent
 * currently has to run an HTTP server on loopback. That means a bound socket, a port to coordinate,
 * and a foreground service (with its permanent notification) to survive Doze. All of that to move
 * a few hundred bytes between two processes on the same device.
 *
 * A [android.content.ContentProvider] already provides exactly the primitive MCP needs:
 * [android.content.ContentResolver.call] is a single synchronous binder round trip that takes a
 * [android.os.Bundle] and returns one. The provider process is started on demand by the system and
 * torn down when idle — **no foreground service, no socket, no port**.
 *
 * Crucially, the entire contract here is *strings and a Bundle*. Unlike an AIDL interface, there is
 * no generated stub to keep in sync and **no compile-time dependency between the two apps**. Either
 * side can be implemented against this document alone, in any language that can talk to a
 * ContentProvider. That is what makes it viable as a cross-vendor convention rather than a
 * Pebble-specific hack.
 *
 * ## Server side (the app exposing tools)
 *
 * ```xml
 * <provider
 *     android:name=".MyMcpProvider"
 *     android:authorities="${applicationId}.mcp"
 *     android:exported="true">
 *     <intent-filter>
 *         <action android:name="org.modelcontextprotocol.android.action.MCP_PROVIDER" />
 *     </intent-filter>
 *     <meta-data android:name="org.modelcontextprotocol.android.version" android:value="1" />
 *     <meta-data android:name="org.modelcontextprotocol.android.label" android:value="@string/mcp_label" />
 * </provider>
 * ```
 *
 * ## Client side (the agent)
 *
 * Discovery is [android.content.pm.PackageManager.queryIntentContentProviders] against
 * [ACTION_MCP_PROVIDER]. On Android 11+ this requires a `<queries>` declaration, which this
 * library's own manifest contributes to every consumer via manifest merging.
 *
 * ## Exchange
 *
 * One [android.content.ContentResolver.call] per JSON-RPC frame:
 *
 * | | |
 * |---|---|
 * | `method`   | [METHOD_EXCHANGE] |
 * | `arg`      | unused, pass `null` |
 * | `extras`   | [KEY_PROTOCOL_VERSION] (int), [KEY_SESSION_ID] (String), [KEY_MESSAGE] (String: one JSON-RPC frame) |
 * | returns    | Bundle with [KEY_MESSAGE] for a response, or `null` for a notification |
 *
 * Because the transport is a dumb pipe for JSON-RPC frames, it carries the whole of MCP — anything
 * the official SDKs can encode works without touching this layer.
 *
 * ## Sessions
 *
 * MCP is stateful — `initialize` negotiates capabilities every later call depends on — while
 * `call()` is a series of unrelated binder transactions. [KEY_SESSION_ID] bridges the two, playing
 * the same role as `Mcp-Session-Id` in the Streamable HTTP transport: the client mints an opaque id
 * per connection and repeats it on every exchange, and the server keeps one MCP session per
 * (caller, session id) pair.
 *
 * It must be per *connection*, not per app: two agents in one process, or one agent reconnecting,
 * are distinct MCP sessions and sharing one would make the second `initialize` fail.
 *
 * Clients should send [METHOD_CLOSE_SESSION] when done. Servers must not rely on it — callers
 * crash — so they also evict sessions idle for longer than [SESSION_IDLE_TIMEOUT_MILLIS].
 *
 * ## Deliberate limits of v1
 *
 * - **Request/response only.** `call()` has no way for the server to initiate a message, so
 *   server-initiated notifications, sampling and progress are not available. Tools, prompts and
 *   resources all work, since they are client-initiated.
 * - **~1 MB ceiling.** A binder transaction buffer is ~1 MB *shared across the process*. Messages
 *   are capped at [MAX_MESSAGE_BYTES] and a compliant server must fail loudly rather than risk a
 *   `TransactionTooLargeException`. Streaming large payloads over a
 *   [android.os.ParcelFileDescriptor] is the obvious v2 extension.
 * - **Blocking.** `call()` occupies one of the provider's 16 binder threads for its duration. Tools
 *   that take seconds (a network call, an LLM turn) should return a handle and let the client poll
 *   rather than hold the thread.
 * - **Not available before first unlock.** Providers in credential-encrypted storage do not exist
 *   until the user unlocks after a reboot. "Screen locked" is fine; "rebooted and never unlocked"
 *   is not, unless the provider is direct-boot aware.
 *
 * ## On the namespace
 *
 * `org.modelcontextprotocol.android.*` is used here because that is what these identifiers *should*
 * be if this becomes a convention. It is **provisional** — nobody has blessed it. Treat the string
 * constants as unstable until that conversation happens.
 */
public object McpProviderContract {

    /** Intent action identifying a ContentProvider that speaks this protocol. */
    public const val ACTION_MCP_PROVIDER: String =
        "org.modelcontextprotocol.android.action.MCP_PROVIDER"

    /**
     * Optional permission a provider may require of its callers via `android:permission`.
     *
     * This is a blunt instrument: a `normal` protection level is granted to anyone who asks, and
     * `signature` restricts to your own apps. Neither expresses "this specific agent, because the
     * user said so". For anything user-facing prefer per-caller authorization — see
     * [McpContentProvider.isCallerAllowed], which is checked on every call and can be backed by
     * whatever consent UI the provider app wants.
     */
    public const val PERMISSION_ACCESS_MCP: String =
        "org.modelcontextprotocol.android.permission.ACCESS_MCP"

    /** `<meta-data>` key: protocol version implemented, as an integer. Absent means 1. */
    public const val META_DATA_VERSION: String = "org.modelcontextprotocol.android.version"

    /** `<meta-data>` key: optional human-readable label. Falls back to the app label. */
    public const val META_DATA_LABEL: String = "org.modelcontextprotocol.android.label"

    /** Version of this contract. */
    public const val PROTOCOL_VERSION: Int = 1

    /** Carries one JSON-RPC frame in each direction. */
    public const val METHOD_EXCHANGE: String = "mcp.exchange"

    /**
     * Releases the session named by [KEY_SESSION_ID]. Advisory — a server must survive never
     * receiving it, since callers crash.
     */
    public const val METHOD_CLOSE_SESSION: String = "mcp.closeSession"

    /** Bundle key (in): protocol version the client is speaking, as an `Int`. */
    public const val KEY_PROTOCOL_VERSION: String = "mcp.protocolVersion"

    /**
     * Bundle key (in): opaque client-generated session id, as a `String`.
     *
     * One per connection, stable for that connection's lifetime. See the "Sessions" section above.
     */
    public const val KEY_SESSION_ID: String = "mcp.sessionId"

    /** Bundle key (in/out): a single JSON-RPC frame, as a `String`. */
    public const val KEY_MESSAGE: String = "mcp.message"

    /**
     * Bundle key (out): a transport-level failure, as a `String`.
     *
     * For protocol-level failures prefer a JSON-RPC error object in [KEY_MESSAGE]. This key is for
     * the cases where no meaningful JSON-RPC response exists — an unsupported protocol version, a
     * rejected caller, an oversized message.
     */
    public const val KEY_ERROR: String = "mcp.error"

    /**
     * Largest permitted [KEY_MESSAGE] payload, in UTF-8 bytes.
     *
     * Half of the nominal ~1 MB binder buffer, because that buffer is shared process-wide and a
     * transaction that overruns it takes down an unrelated call rather than this one.
     */
    public const val MAX_MESSAGE_BYTES: Int = 512 * 1024
}
