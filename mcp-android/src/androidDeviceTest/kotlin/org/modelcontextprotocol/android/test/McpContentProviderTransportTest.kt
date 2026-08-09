package org.modelcontextprotocol.android.test

import android.content.Context
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import org.modelcontextprotocol.android.McpContentProviderClientTransport
import org.modelcontextprotocol.android.McpProviderContract
import org.modelcontextprotocol.android.McpProviderDiscovery
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * End-to-end exercise of [McpProviderContract] over a real binder boundary.
 *
 * The provider under test runs in `:mcpprovider` (see the test AndroidManifest), so every call here
 * is marshalled through Parcel and back exactly as it would be between two separately installed
 * apps. [callToolCrossesProcessBoundary] asserts that explicitly rather than trusting the manifest.
 */
class McpContentProviderTransportTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun <T> withClient(
        authority: String = TestMcpProvider.AUTHORITY,
        block: suspend (Client) -> T,
    ): T = runBlocking {
        val client = Client(Implementation(name = "instrumentation-test", version = "1.0.0"))
        client.connect(McpContentProviderClientTransport(context, authority))
        try {
            block(client)
        } finally {
            client.close()
        }
    }

    @Test
    fun initializeNegotiatesWithProvider() = withClient { client ->
        // serverVersion is only populated once the initialize handshake has round-tripped.
        val serverInfo = assertNotNull(client.serverVersion, "initialize did not complete")
        assertEquals("test-provider", serverInfo.name)
        assertEquals(TestMcpProvider.TEST_INSTRUCTIONS, client.serverInstructions)
    }

    @Test
    fun listToolsReturnsRegisteredTools() = withClient { client ->
        val names = client.listTools().tools.map { it.name }.toSet()
        assertEquals(setOf("echo", "whereami", "boom"), names)
    }

    @Test
    fun callToolRoundTripsArguments() = withClient { client ->
        val result = client.callTool("echo", mapOf("text" to JsonPrimitive("hello ring")))
        val text = (result.content.single() as TextContent).text
        assertEquals("echo: hello ring", text)
    }

    @Test
    fun callToolCrossesProcessBoundary() = withClient { client ->
        val result = client.callTool("whereami", emptyMap())
        val providerPid = (result.content.single() as TextContent).text.trim().toInt()

        assertNotEquals(
            Process.myPid(),
            providerPid,
            "Tool ran in the test process, so this exercised an in-process shortcut rather than " +
                "a binder transaction — check android:process on the test provider",
        )
    }

    @Test
    fun toolErrorsSurfaceAsIsError() = withClient { client ->
        val result = client.callTool("boom", emptyMap())
        assertEquals(true, result.isError)
    }

    @Test
    fun sessionIsReusedAcrossCalls() = withClient { client ->
        // A second call on the same transport must not need a second initialize; if session
        // bookkeeping were broken this would fail with a protocol error rather than echo back.
        assertEquals(
            "echo: one",
            (client.callTool("echo", mapOf("text" to JsonPrimitive("one"))).content.single() as TextContent).text,
        )
        assertEquals(
            "echo: two",
            (client.callTool("echo", mapOf("text" to JsonPrimitive("two"))).content.single() as TextContent).text,
        )
    }

    @Test
    fun concurrentClientsFromOneAppGetIndependentSessions() = runBlocking {
        // The provider cannot key sessions by calling package: both of these share one. The second
        // initialize would land on the first client's completed handshake and be rejected with
        // "Server already initialized".
        val first = Client(Implementation(name = "agent-one", version = "1.0.0"))
        val second = Client(Implementation(name = "agent-two", version = "1.0.0"))
        first.connect(McpContentProviderClientTransport(context, TestMcpProvider.AUTHORITY))
        try {
            second.connect(McpContentProviderClientTransport(context, TestMcpProvider.AUTHORITY))
            try {
                // Interleaved, so this fails if the two ended up sharing one session's state.
                assertEquals(
                    "echo: from one",
                    first.echo("from one"),
                )
                assertEquals(
                    "echo: from two",
                    second.echo("from two"),
                )
                assertEquals(
                    "echo: one again",
                    first.echo("one again"),
                )
            } finally {
                second.close()
            }
        } finally {
            first.close()
        }
    }

    @Test
    fun clientCanReconnectAfterClosing() = runBlocking {
        // Closing releases the session on the provider; a fresh connection must be able to
        // handshake again rather than find the old session still parked there.
        repeat(3) { attempt ->
            val client = Client(Implementation(name = "reconnecting-agent", version = "1.0.0"))
            client.connect(McpContentProviderClientTransport(context, TestMcpProvider.AUTHORITY))
            try {
                assertEquals("echo: attempt $attempt", client.echo("attempt $attempt"))
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun discoveryFindsProviderDeclaringTheIntentFilter() {
        val providers = McpProviderDiscovery.discover(context)
        val found = assertNotNull(
            providers.firstOrNull { it.authority == TestMcpProvider.AUTHORITY },
            "discover() did not return the test provider; found: ${providers.map { it.authority }}",
        )
        assertEquals("Test Provider", found.label)
        assertEquals(McpProviderContract.PROTOCOL_VERSION, found.protocolVersion)
        assertEquals(context.packageName, found.packageName)
    }

    @Test
    fun discoverySkipsProvidersWithoutTheIntentFilter() {
        val authorities = McpProviderDiscovery.discover(context).map { it.authority }
        assertTrue(
            DenyingMcpProvider.AUTHORITY !in authorities,
            "A provider with no MCP intent-filter must not be discoverable",
        )
    }

    @Test
    fun rejectedCallerGetsTransportError() {
        val failure = assertFailsWith<Exception> {
            withClient(DenyingMcpProvider.AUTHORITY) { it.listTools() }
        }
        // The whole chain — provider rejection, KEY_ERROR bundle, transport error — must survive
        // as a readable message rather than an opaque binder failure.
        assertContains(
            failure.stackTraceToString(),
            "Caller not authorized",
            message = "Expected the provider's rejection reason to reach the client",
        )
    }

    @Test
    fun missingProviderFailsWithActionableMessage() {
        val failure = assertFailsWith<Exception> {
            withClient("org.modelcontextprotocol.android.test.does.not.exist") { it.listTools() }
        }
        assertContains(failure.stackTraceToString(), "No MCP ContentProvider with authority")
    }
}

private suspend fun Client.echo(text: String): String =
    (callTool("echo", mapOf("text" to JsonPrimitive(text))).content.single() as TextContent).text
