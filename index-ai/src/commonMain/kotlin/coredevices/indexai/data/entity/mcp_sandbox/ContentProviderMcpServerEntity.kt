package coredevices.indexai.data.entity.mcp_sandbox

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * An app installed on this device that exposes MCP tools over a ContentProvider.
 *
 * Unlike [HttpMcpServerEntity] there is nothing here for the user to type: everything is read from
 * the provider's manifest at discovery time. What is stored is the *decision* — the row exists
 * because the user turned this app on.
 *
 * The authority is the primary key rather than a generated id because it is already unique across
 * the device (Android refuses to install two apps claiming one authority), and it is what the
 * transport addresses.
 *
 * [packageName] and [label] are cached so the settings screen can render a previously enabled app
 * that is currently uninstalled, instead of silently dropping it.
 */
@Entity
data class ContentProviderMcpServerEntity(
    @PrimaryKey val authority: String,
    val packageName: String,
    val label: String,
)
