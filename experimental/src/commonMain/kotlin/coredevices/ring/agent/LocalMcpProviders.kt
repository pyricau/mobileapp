package coredevices.ring.agent

import coredevices.mcp.client.McpIntegration
import io.modelcontextprotocol.kotlin.sdk.types.Implementation

/**
 * An app installed on this device that offers MCP tools.
 *
 * The platform-neutral shape of `org.modelcontextprotocol.android.McpProviderInfo`, so the settings
 * screen and repository can be common code even though only Android can produce one.
 */
data class LocalMcpProvider(
    val packageName: String,
    val authority: String,
    val label: String,
)

/**
 * Apps on this device exposing MCP tools over a ContentProvider.
 *
 * Empty on platforms without the concept — iOS has no equivalent, since an app there cannot be
 * woken by another app to answer a query.
 */
expect fun discoverLocalMcpProviders(): List<LocalMcpProvider>

/**
 * Connects to a local provider by [authority], or returns null where that isn't possible.
 *
 * Null rather than throwing because a stored provider whose app has since been uninstalled is an
 * ordinary situation, not an error: the session should come up without it.
 */
expect fun createLocalMcpIntegration(
    name: String,
    authority: String,
    implementation: Implementation,
): McpIntegration?
