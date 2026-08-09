package coredevices.indexai.data.entity.mcp_sandbox

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    indices = [
        Index(value = ["groupId"]),
        Index(value = ["authority"])
    ],
    primaryKeys = ["groupId", "authority"],
    foreignKeys = [
        ForeignKey(
            entity = McpSandboxGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ContentProviderMcpServerEntity::class,
            parentColumns = ["authority"],
            childColumns = ["authority"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ContentProviderMcpGroupAssociation(
    val groupId: Long,
    val authority: String,
)
