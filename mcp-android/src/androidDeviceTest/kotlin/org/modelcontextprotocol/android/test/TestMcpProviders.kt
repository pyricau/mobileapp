package org.modelcontextprotocol.android.test

import android.os.Process
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.modelcontextprotocol.android.McpContentProvider

/**
 * A provider that accepts anything, declared in the test manifest with `android:process` so that
 * calls to it are genuinely marshalled across a process boundary rather than short-circuited
 * in-process. Its `whereami` tool reports the pid it ran in, which is what lets the test *prove*
 * that rather than assume it.
 */
class TestMcpProvider : McpContentProvider() {

    override fun createServer(): Server = Server(
        serverInfo = Implementation(name = "test-provider", version = "1.0.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null)),
        ),
        instructions = TEST_INSTRUCTIONS,
    ).apply {
        addTool(
            name = "echo",
            description = "Echoes back the supplied text",
            inputSchema = ToolSchema(
                properties = buildJsonObject { putJsonObject("text") { put("type", "string") } },
                required = listOf("text"),
            ),
        ) { request ->
            val text = request.arguments?.get("text")?.jsonPrimitive?.content.orEmpty()
            CallToolResult(content = listOf(TextContent("echo: $text")))
        }

        addTool(name = "whereami", description = "Reports the pid this tool executed in") {
            CallToolResult(content = listOf(TextContent(Process.myPid().toString())))
        }

        addTool(name = "boom", description = "Always fails, to exercise the error path") {
            CallToolResult(
                content = listOf(TextContent("tool deliberately failed")),
                isError = true,
            )
        }
    }

    override fun isCallerAllowed(callingPackages: List<String>): Boolean = true

    companion object {
        const val AUTHORITY = "org.modelcontextprotocol.android.test.mcp"
        const val TEST_INSTRUCTIONS = "Test MCP provider reached over a ContentProvider."
    }
}

/** Rejects every caller, so the test can check that authorization is actually enforced. */
class DenyingMcpProvider : McpContentProvider() {

    override fun createServer(): Server = Server(
        serverInfo = Implementation(name = "denying-provider", version = "1.0.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null)),
        ),
    )

    override fun isCallerAllowed(callingPackages: List<String>): Boolean = false

    companion object {
        const val AUTHORITY = "org.modelcontextprotocol.android.test.denied"
    }
}
