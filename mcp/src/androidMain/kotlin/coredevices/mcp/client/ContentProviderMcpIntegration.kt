package coredevices.mcp.client

import android.content.Context
import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import org.modelcontextprotocol.android.McpContentProviderClientTransport
import org.modelcontextprotocol.android.McpProviderInfo

/**
 * An MCP server exposed by another app on this device, reached over its ContentProvider.
 *
 * The difference from [HttpMcpIntegration] is entirely in the transport: no network, no server to
 * keep alive, no credentials to store. The provider app's process is started by the system when a
 * call arrives and reclaimed when it goes idle, so a tool that is used twice a day costs nothing
 * for the rest of the day.
 *
 * See [org.modelcontextprotocol.android.McpProviderContract] for the wire format, and
 * [org.modelcontextprotocol.android.McpProviderDiscovery] for finding installed providers.
 */
class ContentProviderMcpIntegration(
    context: Context,
    name: String,
    implementation: Implementation,
    private val authority: String,
) : SdkMcpIntegration(name, implementation) {

    constructor(
        context: Context,
        provider: McpProviderInfo,
        implementation: Implementation,
    ) : this(context, provider.label, implementation, provider.authority)

    override val transport: Transport = McpContentProviderClientTransport(context, authority)
}
