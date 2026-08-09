package coredevices.mcp.client

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.ktor.serialization.kotlinx.json.json
import io.modelcontextprotocol.kotlin.sdk.client.SseClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.shared.Transport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation

enum class HttpMcpProtocol {
    Streaming,
    Sse
}

/**
 * An MCP server reached over the network.
 *
 * Everything past the transport — tools, prompts, caching, result decoding — lives in
 * [SdkMcpIntegration].
 */
class HttpMcpIntegration(
    name: String,
    implementation: Implementation,
    private val url: String,
    protocol: HttpMcpProtocol = HttpMcpProtocol.Sse,
    authHeader: String? = null
): SdkMcpIntegration(name, implementation) {

    override val transport: Transport = when (protocol) {
        HttpMcpProtocol.Streaming -> StreamableHttpClientTransport(httpClient(authHeader), url)
        HttpMcpProtocol.Sse -> SseClientTransport(httpClient(authHeader), url)
    }

    private fun httpClient(authHeader: String?) = HttpClient {
        install(SSE)
        install(ContentNegotiation) {
            json()
        }
        if (authHeader != null) {
            defaultRequest {
                header("Authorization", authHeader)
            }
        }
    }
}
