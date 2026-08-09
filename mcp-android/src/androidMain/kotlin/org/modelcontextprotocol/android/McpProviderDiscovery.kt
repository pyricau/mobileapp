package org.modelcontextprotocol.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo

/**
 * An installed app exposing MCP tools over [McpProviderContract].
 *
 * @property packageName owning app, and the identity to show the user
 * @property authority ContentProvider authority to pass to [McpContentProviderClientTransport]
 * @property label display name, from [McpProviderContract.META_DATA_LABEL] or the app label
 * @property protocolVersion contract version the provider claims
 * @property requiredPermission permission the provider demands of callers, if any
 */
public data class McpProviderInfo(
    public val packageName: String,
    public val authority: String,
    public val label: String,
    public val protocolVersion: Int,
    public val requiredPermission: String?,
)

/**
 * Finds installed apps that expose MCP tools.
 *
 * This is what makes the UX work: rather than asking someone to type a URL and paste a bearer
 * token, an agent can show a list of MCP-capable apps already on the phone and let the user tick
 * the ones it may use.
 *
 * ### Package visibility
 *
 * On Android 11+ (API 30) an app cannot see arbitrary other apps without declaring what it is
 * looking for. This library's manifest contributes the required `<queries>` entry, so any consumer
 * gets it through manifest merging without extra work.
 */
public object McpProviderDiscovery {

    /** Every installed provider speaking a protocol version this library understands. */
    public fun discover(context: Context): List<McpProviderInfo> {
        val packageManager = context.packageManager
        val intent = Intent(McpProviderContract.ACTION_MCP_PROVIDER)

        @Suppress("DEPRECATION") // The PackageManager.ResolveInfoFlags overload is API 33+.
        val resolved = packageManager.queryIntentContentProviders(
            intent,
            PackageManager.GET_META_DATA,
        )

        return resolved.mapNotNull { it.providerInfo?.toMcpProviderInfo(packageManager) }
            .filter { it.protocolVersion <= McpProviderContract.PROTOCOL_VERSION }
            .distinctBy { it.authority }
            .sortedBy { it.label.lowercase() }
    }

    /** The provider with this [authority], or null when it isn't installed or isn't visible. */
    public fun findByAuthority(context: Context, authority: String): McpProviderInfo? =
        discover(context).firstOrNull { it.authority == authority }

    private fun ProviderInfo.toMcpProviderInfo(packageManager: PackageManager): McpProviderInfo? {
        val authority = authority ?: return null
        val metaDataLabel = metaData?.getString(McpProviderContract.META_DATA_LABEL)
        return McpProviderInfo(
            packageName = packageName,
            // An authority attribute may legally hold several semicolon-separated authorities; the
            // first is the canonical one.
            authority = authority.substringBefore(';'),
            label = metaDataLabel
                ?: runCatching { loadLabel(packageManager).toString() }.getOrNull()
                ?: packageName,
            // aapt2 infers the type of an android:value, so a bare 1 arrives as an Int but
            // "1" or "@string/..." arrives as a String. Accept both rather than silently
            // reporting version 1 for a provider that declared something else.
            protocolVersion = metaData?.let { meta ->
                val key = McpProviderContract.META_DATA_VERSION
                when (val raw = meta.get(key)) {
                    is Int -> raw
                    is String -> raw.toIntOrNull()
                    else -> null
                }
            } ?: McpProviderContract.PROTOCOL_VERSION,
            requiredPermission = readPermission ?: writePermission,
        )
    }
}
