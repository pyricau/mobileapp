package coredevices.ring.agent

import android.content.Context
import co.touchlab.kermit.Logger
import coredevices.mcp.client.ContentProviderMcpIntegration
import coredevices.mcp.client.McpIntegration
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import org.koin.mp.KoinPlatform
import org.modelcontextprotocol.android.McpProviderDiscovery

private val logger = Logger.withTag("LocalMcpProviders")

actual fun discoverLocalMcpProviders(): List<LocalMcpProvider> {
    val context: Context = KoinPlatform.getKoin().get()
    return try {
        McpProviderDiscovery.discover(context).map {
            LocalMcpProvider(
                packageName = it.packageName,
                authority = it.authority,
                label = it.label,
            )
        }
    } catch (e: Exception) {
        logger.e(e) { "Failed to discover local MCP providers" }
        emptyList()
    }
}

actual fun createLocalMcpIntegration(
    name: String,
    authority: String,
    implementation: Implementation,
): McpIntegration? {
    val context: Context = KoinPlatform.getKoin().get()
    return ContentProviderMcpIntegration(
        context = context,
        name = name,
        implementation = implementation,
        authority = authority,
    )
}
