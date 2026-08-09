package org.modelcontextprotocol.android.test

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.modelcontextprotocol.android.McpContentProviderClientTransport
import org.modelcontextprotocol.android.McpProviderDiscovery
import java.io.FileInputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The real thing: this test process talks MCP to a *separately installed app*.
 *
 * [McpContentProviderTransportTest] proves the transport works across a process boundary, but both
 * ends are still one APK signed by one key with one uid. Here the server is
 * `:mcp-android-sample`, a genuinely different app — different uid, subject to package visibility
 * filtering, and free to refuse. That makes this the test that says an agent could actually use
 * tools from an app someone else shipped.
 *
 * `:mcp-android-sample:installDebug` is wired as a dependency of the device test task, so running
 * `connectedAndroidDeviceTest` installs the sample app first.
 */
class SampleAppCrossAppTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun revokeAccess() = setSampleAppAccess(allowed = false)

    @After
    fun cleanUp() = setSampleAppAccess(allowed = false)

    @Test
    fun sampleAppIsDiscoverableAsAnMcpProvider() {
        val providers = McpProviderDiscovery.discover(context)
        val sample = assertNotNull(
            providers.firstOrNull { it.packageName == SAMPLE_PACKAGE },
            "The sample app was not discovered. Installed providers: " +
                "${providers.map { it.packageName }}. Is :mcp-android-sample installed?",
        )
        assertEquals(SAMPLE_AUTHORITY, sample.authority)
        // From the <meta-data> label, not the app label, so this also checks meta-data parsing
        // survives the aapt2 string/int inference.
        assertEquals("Notes", sample.label)
        assertEquals(1, sample.protocolVersion)
    }

    @Test
    fun unapprovedAgentIsRefused() {
        // The default. An installed app is not entitled to another app's data just because it
        // found the provider.
        val failure = assertFailsWith<Exception> {
            withSampleApp { it.listTools() }
        }
        assertContains(failure.stackTraceToString(), "Caller not authorized")
    }

    @Test
    fun approvedAgentCanListAndCallTools() {
        setSampleAppAccess(allowed = true)

        withSampleApp { client ->
            val tools = client.listTools().tools.map { it.name }.toSet()
            assertTrue(
                tools.containsAll(setOf("list_notes", "add_note", "search_notes", "delete_note")),
                "Unexpected tools from the sample app: $tools",
            )

            val added = client.callTool(
                "add_note",
                mapOf("text" to JsonPrimitive(NOTE_TEXT)),
            ).text()
            assertContains(added, "Added note")

            // Written by one app, read back by another, through a process that was not running
            // when this test started.
            assertContains(client.callTool("list_notes", emptyMap()).text(), NOTE_TEXT)

            val found = client.callTool(
                "search_notes",
                mapOf("query" to JsonPrimitive("cross-app")),
            ).text()
            assertContains(found, NOTE_TEXT)
        }
    }

    @Test
    fun revokingAccessTakesEffectImmediately() {
        setSampleAppAccess(allowed = true)
        withSampleApp { assertTrue(it.listTools().tools.isNotEmpty()) }

        setSampleAppAccess(allowed = false)
        val failure = assertFailsWith<Exception> {
            withSampleApp { it.listTools() }
        }
        // isCallerAllowed runs per call rather than per session, so a revoked agent stops working
        // without the user having to kill anything.
        assertContains(failure.stackTraceToString(), "Caller not authorized")
    }

    @Test
    fun toolsCanReadDeviceStateTheAgentCannotReachItself() {
        setSampleAppAccess(allowed = true)
        withSampleApp { client ->
            val level = client.callTool("battery_level", emptyMap()).text()
            assertTrue(
                level.removeSuffix("%").trim().toIntOrNull() != null,
                "Expected a battery percentage, got '$level'",
            )
        }
    }

    private fun <T> withSampleApp(block: suspend (Client) -> T): T = runBlocking {
        val client = Client(Implementation(name = "cross-app-test", version = "1.0.0"))
        client.connect(McpContentProviderClientTransport(context, SAMPLE_AUTHORITY))
        try {
            block(client)
        } finally {
            client.close()
        }
    }

    /**
     * Flips the sample app's approval for this test's package.
     *
     * Goes through the shell so it exercises the sample's real authorization store rather than a
     * back door: the receiver is protected by WRITE_SECURE_SETTINGS, which only the shell holds.
     */
    private fun setSampleAppAccess(allowed: Boolean) {
        val output = shell(
            "am broadcast -a $SAMPLE_PACKAGE.SET_AGENT_ACCESS " +
                "-n $SAMPLE_PACKAGE/.AccessControlReceiver " +
                "--es package ${context.packageName} --ez allowed $allowed",
        )
        check("result=0" in output) {
            "Failed to set sample app access (allowed=$allowed): $output"
        }
    }

    private fun shell(command: String): String {
        val descriptor = InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .executeShellCommand(command)
        // Reading to EOF is what makes this synchronous; the command is still running otherwise.
        return FileInputStream(descriptor.fileDescriptor).use { it.readBytes().decodeToString() }
    }

    private companion object {
        const val SAMPLE_PACKAGE = "org.modelcontextprotocol.android.sample"
        const val SAMPLE_AUTHORITY = "org.modelcontextprotocol.android.sample.mcp"
        const val NOTE_TEXT = "written by a cross-app MCP call"
    }
}

private fun io.modelcontextprotocol.kotlin.sdk.types.CallToolResult.text(): String =
    content.filterIsInstance<TextContent>().joinToString("\n") { it.text.orEmpty() }
