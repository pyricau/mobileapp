package coredevices.ring.agent

import coredevices.mcp.client.McpIntegration
import io.modelcontextprotocol.kotlin.sdk.types.Implementation

// iOS has no equivalent: an app cannot be started on demand by another app to answer a query, so
// there is nothing to discover and nothing to connect to.
actual fun discoverLocalMcpProviders(): List<LocalMcpProvider> = emptyList()

actual fun createLocalMcpIntegration(
    name: String,
    authority: String,
    implementation: Implementation,
): McpIntegration? = null
