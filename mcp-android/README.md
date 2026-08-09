# MCP over Android ContentProvider

A local, cross-app [MCP](https://modelcontextprotocol.io) transport for Android. An app exposes
tools by declaring a `ContentProvider`; an on-device agent calls them over binder.

No socket, no port, no foreground service, no notification, no token. Between calls, neither
process runs.

## Why not loopback HTTP

The usual way to expose MCP from an Android app is to run an HTTP server on `127.0.0.1`. That means
binding a socket, agreeing a port out of band, and holding a foreground service — with its permanent
notification — so Doze doesn't kill it. All of that to move a few hundred bytes between two
processes on the same device, and the port is reachable by every other app on the phone.

`ContentResolver.call()` is already the primitive MCP needs: one synchronous binder round trip
carrying a `Bundle` and returning one. The system starts the provider process on demand and reclaims
it when idle.

## Why not AIDL

AIDL would work, but it requires an identical `.aidl` file compiled into both apps. Two vendors
would have to ship and version a shared interface definition in lockstep, which is exactly the kind
of coupling that stops a convention from spreading.

The contract here is **strings and a Bundle**. There is no generated stub, no shared artifact, and
no compile-time dependency between the two apps — either side can be written from
[`McpProviderContract`](src/androidMain/kotlin/org/modelcontextprotocol/android/McpProviderContract.kt)
alone, in any language that can reach a ContentProvider.

## Why not AppFunctions

[AppFunctions](https://developer.android.com/reference/androidx/appfunctions/package-summary)
(Android 16+) is Google's answer to the same problem and is a better long-term home for it. But
`EXECUTE_APP_FUNCTIONS` is privileged: the caller has to be a system assistant or blessed by Google.
A third-party agent — including a watch or ring companion app — structurally cannot be one. This
works today, on API 26+, for anyone.

## Exposing tools from your app

```kotlin
class MyMcpProvider : McpContentProvider() {

    override fun createServer(): Server = Server(
        serverInfo = Implementation(name = "my-app", version = "1.0.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null)),
        ),
    ).apply {
        addTool(name = "add_todo", description = "Adds a todo item", inputSchema = schema) { request ->
            CallToolResult(content = listOf(TextContent("Added")))
        }
    }

    // No default: see "Authorization" below.
    override fun isCallerAllowed(callingPackages: List<String>): Boolean =
        callingPackages.any { it in userApprovedAgents }
}
```

```xml
<provider
    android:name=".MyMcpProvider"
    android:authorities="${applicationId}.mcp"
    android:exported="true">
    <intent-filter>
        <action android:name="org.modelcontextprotocol.android.action.MCP_PROVIDER" />
    </intent-filter>
    <meta-data android:name="org.modelcontextprotocol.android.version" android:value="1" />
    <meta-data android:name="org.modelcontextprotocol.android.label" android:value="@string/mcp_label" />
</provider>
```

The server is a plain [MCP Kotlin SDK](https://github.com/modelcontextprotocol/kotlin-sdk) `Server`.
The transport is a dumb pipe for JSON-RPC frames, so anything the SDK can encode works without
touching this layer.

## Consuming tools in your agent

```kotlin
// What's installed?
val providers = McpProviderDiscovery.discover(context)

// Talk to one, using the SDK's normal Client.
val client = Client(Implementation("my-agent", "1.0"))
client.connect(McpContentProviderClientTransport(context, providers.first().authority))
val tools = client.listTools()
```

Discovery uses `queryIntentContentProviders`, which on Android 11+ needs a `<queries>` declaration.
This library's manifest contributes it, so consumers get it through manifest merging.

## Authorization

`isCallerAllowed` has no default, deliberately. It receives the packages sharing the calling uid,
resolved from `Binder.getCallingUid()` — trustworthy, unlike anything a caller could put in the
Bundle — and runs on every call, so revoking access takes effect immediately.

A manifest `android:permission` cannot express what's actually wanted here. `normal` is granted to
anyone who asks; `signature` restricts to your own apps. Neither is "the assistant the user picked",
so that decision belongs in the app that owns the data. See
[`mcp-android-sample`](../mcp-android-sample) for a worked example with a consent screen.

## Limits of v1

- **Request/response only.** `call()` gives the server no way to speak first, so server-initiated
  notifications, sampling and progress are out. Tools, prompts and resources are all
  client-initiated and work.
- **~1 MB ceiling.** The binder transaction buffer is ~1 MB *shared process-wide*. Messages are
  capped at 512 KB and oversized ones fail loudly rather than risk taking down an unrelated
  transaction. Streaming over a `ParcelFileDescriptor` is the obvious v2 extension.
- **Blocking.** A call occupies one of the provider's 16 binder threads for its duration. Slow tools
  should return a handle and let the client poll.
- **Not available before first unlock.** Providers in credential-encrypted storage don't exist until
  the user unlocks after a reboot. A locked screen is fine; "rebooted and never unlocked" is not.

## Status of the namespace

`org.modelcontextprotocol.android.*` is used here because that is what these identifiers *should* be
if this becomes a convention. It is **provisional** — nobody has blessed it. Treat the string
constants as unstable until that conversation happens.
