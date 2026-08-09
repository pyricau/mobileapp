package org.modelcontextprotocol.android.sample

import android.os.BatteryManager
import android.content.Context
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.modelcontextprotocol.android.McpContentProvider

/**
 * This app's entire agent integration.
 *
 * Everything an app needs to expose MCP tools on-device is here and in the `<provider>` block of
 * the manifest: a [Server] built with the official Kotlin SDK, and a decision about who may call.
 * No foreground service, no notification, no loopback socket, no port to negotiate, no token to
 * store. Between calls this process does not run.
 *
 * The tools deliberately span the two things an on-device MCP server is for: the app's own data
 * ([NotesStore], which the user can watch change in [MainActivity] while an agent works) and device
 * state the agent has no other way to reach ([BatteryManager]).
 */
class NotesMcpProvider : McpContentProvider() {

    private val appContext: Context get() = checkNotNull(context) { "Provider not attached" }
    private val notes by lazy { NotesStore(appContext) }
    private val access by lazy { AgentAccessStore(appContext) }

    override fun isCallerAllowed(callingPackages: List<String>): Boolean {
        val allowed = callingPackages.any { access.isAllowed(it) }
        if (!allowed) {
            // So MainActivity can offer this caller to the user instead of asking them to type a
            // package name. Recording a rejected caller is not granting it anything.
            callingPackages.forEach { access.recordDeniedCaller(it) }
        }
        return allowed
    }

    override fun createServer(): Server = Server(
        serverInfo = Implementation(name = "notes-sample", version = "1.0.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = null)),
        ),
        instructions = "Notes stored on the user's phone. Use list_notes before add_note when the " +
            "user refers to an existing note.",
    ).apply {
        addTool(
            name = "list_notes",
            description = "Lists every note stored on this device",
        ) {
            val all = notes.list()
            CallToolResult(
                content = listOf(
                    TextContent(
                        if (all.isEmpty()) {
                            "No notes."
                        } else {
                            all.joinToString("\n") { "${it.id}: ${it.text}" }
                        },
                    ),
                ),
            )
        }

        addTool(
            name = "add_note",
            description = "Stores a new note on this device",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("text") {
                        put("type", "string")
                        put("description", "The note's content")
                    }
                },
                required = listOf("text"),
            ),
        ) { request ->
            val text = request.arguments?.get("text")?.jsonPrimitive?.content.orEmpty()
            if (text.isBlank()) {
                CallToolResult(
                    content = listOf(TextContent("A note needs some text.")),
                    isError = true,
                )
            } else {
                val note = notes.add(text)
                CallToolResult(content = listOf(TextContent("Added note ${note.id}.")))
            }
        }

        addTool(
            name = "search_notes",
            description = "Finds notes containing the given text",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("query") { put("type", "string") }
                },
                required = listOf("query"),
            ),
        ) { request ->
            val query = request.arguments?.get("query")?.jsonPrimitive?.content.orEmpty()
            val hits = notes.search(query)
            CallToolResult(
                content = listOf(
                    TextContent(
                        if (hits.isEmpty()) {
                            "No notes match \"$query\"."
                        } else {
                            hits.joinToString("\n") { "${it.id}: ${it.text}" }
                        },
                    ),
                ),
            )
        }

        addTool(
            name = "delete_note",
            description = "Deletes the note with the given id",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("id") { put("type", "integer") }
                },
                required = listOf("id"),
            ),
        ) { request ->
            val id = request.arguments?.get("id")?.jsonPrimitive?.longOrNull
            when {
                id == null -> CallToolResult(
                    content = listOf(TextContent("A numeric note id is required.")),
                    isError = true,
                )
                notes.remove(id) -> CallToolResult(
                    content = listOf(TextContent("Deleted note $id.")),
                )
                else -> CallToolResult(
                    content = listOf(TextContent("No note with id $id.")),
                    isError = true,
                )
            }
        }

        addTool(
            name = "battery_level",
            description = "Reports this phone's battery percentage",
        ) {
            val manager = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            CallToolResult(content = listOf(TextContent("$level%")))
        }
    }
}
