package coredevices.ring.database.room.repository

import androidx.room.Transactor
import androidx.room.useWriterConnection
import coredevices.indexai.agent.ServletRepository
import coredevices.indexai.data.entity.mcp_sandbox.BuiltinMcpGroupAssociation
import coredevices.indexai.data.entity.mcp_sandbox.ContentProviderMcpGroupAssociation
import coredevices.indexai.data.entity.mcp_sandbox.ContentProviderMcpServerEntity
import coredevices.indexai.data.entity.mcp_sandbox.HttpMcpGroupAssociation
import coredevices.indexai.data.entity.mcp_sandbox.HttpMcpServerEntity
import coredevices.indexai.data.entity.mcp_sandbox.McpSandboxGroupEntity
import coredevices.indexai.data.entity.mcp_sandbox.SandboxModelType
import coredevices.indexai.database.dao.BuiltinMcpGroupAssociationDao
import coredevices.indexai.database.dao.ContentProviderMcpGroupAssociationDao
import coredevices.indexai.database.dao.ContentProviderMcpServerDao
import coredevices.indexai.database.dao.HttpMcpGroupAssociationDao
import coredevices.indexai.database.dao.HttpMcpServerDao
import coredevices.indexai.database.dao.McpSandboxGroupDao
import coredevices.ring.database.room.RingDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class McpSandboxRepository(
    private val groupDao: McpSandboxGroupDao,
    private val builtinAssociationDao: BuiltinMcpGroupAssociationDao,
    private val httpMcpServerDao: HttpMcpServerDao,
    private val httpMcpGroupAssociationDao: HttpMcpGroupAssociationDao,
    private val contentProviderMcpServerDao: ContentProviderMcpServerDao,
    private val contentProviderGroupAssociationDao: ContentProviderMcpGroupAssociationDao,
    private val builtinMcpRepository: ServletRepository,
    private val db: RingDatabase
) {
    fun getAllGroupsFlow() = groupDao.getAllFlow()

    fun getDefaultGroupFlow(): Flow<McpSandboxGroupEntity?> =
        groupDao.getAllFlow().map { it.firstOrNull() }

    suspend fun getDefaultGroupId(): Long {
        return groupDao.getAllFlow().first().first().id
    }

    suspend fun updateGroupModelType(groupId: Long, modelType: SandboxModelType) {
        groupDao.updateModelType(groupId, modelType)
    }

    suspend fun createGroup(title: String): Long {
        return groupDao.insertGroup(McpSandboxGroupEntity(title = title))
    }

    suspend fun deleteGroup(groupId: Long) {
        // Associations are removed by FK cascade; servers themselves are kept.
        groupDao.deleteGroup(groupId)
    }

    suspend fun getGroupById(groupId: Long): McpSandboxGroupEntity? {
        return groupDao.getGroupById(groupId)
    }

    fun getMcpServerEntriesForGroup(groupId: Long): Flow<List<McpServerEntry>> {
        return combine(
            builtinAssociationDao.getAssociationsForGroupFlow(groupId).map {
                it.map { McpServerEntry.BuiltinMcpEntry(it.builtinMcpName) }
            },
            httpMcpServerDao.getAllByGroupId(groupId).map {
                it.map { McpServerEntry.HttpServerEntry(it) }
            },
            contentProviderMcpServerDao.getAllByGroupId(groupId).map {
                it.map { McpServerEntry.ContentProviderEntry(it) }
            }
        ) { builtinAssociations, httpEntities, contentProviderEntities ->
            builtinAssociations + httpEntities + contentProviderEntities
        }
    }

    /** All known servers regardless of group membership: builtins, HTTP servers, and local apps. */
    fun getAllServerEntriesFlow(): Flow<List<McpServerEntry>> {
        return combine(
            httpMcpServerDao.getAllFlow(),
            contentProviderMcpServerDao.getAllFlow()
        ) { httpServers, localApps ->
            builtinMcpRepository.getAllServlets().map { McpServerEntry.BuiltinMcpEntry(it.name) } +
                httpServers.map { McpServerEntry.HttpServerEntry(it) } +
                localApps.map { McpServerEntry.ContentProviderEntry(it) }
        }
    }

    /** Enables a discovered on-device provider, or disables it by passing no groups. */
    suspend fun setGroupsForLocalProvider(
        server: ContentProviderMcpServerEntity,
        groupIds: Set<Long>
    ) {
        db.useWriterConnection {
            it.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) {
                if (groupIds.isEmpty()) {
                    // Nothing left to remember about an app the user turned off; the associations
                    // go with it by FK cascade.
                    contentProviderMcpServerDao.deleteByAuthority(server.authority)
                } else {
                    // Upserted rather than inserted-if-absent so a relabelled or reinstalled app
                    // refreshes its cached label and package.
                    contentProviderMcpServerDao.insertServer(server)
                    applyGroupsForEntry(McpServerEntry.ContentProviderEntry(server), groupIds)
                }
            }
        }
    }

    suspend fun getGroupIdsForEntry(entry: McpServerEntry): Set<Long> {
        return when (entry) {
            is McpServerEntry.BuiltinMcpEntry ->
                builtinAssociationDao.getGroupIdsForBuiltin(entry.builtinMcpName)
            is McpServerEntry.HttpServerEntry ->
                httpMcpGroupAssociationDao.getGroupIdsForServer(entry.server.id)
            is McpServerEntry.ContentProviderEntry ->
                contentProviderGroupAssociationDao.getGroupIdsForServer(entry.server.authority)
        }.toSet()
    }

    suspend fun setGroupsForEntry(entry: McpServerEntry, groupIds: Set<Long>) {
        db.useWriterConnection {
            it.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) {
                applyGroupsForEntry(entry, groupIds)
            }
        }
    }

    private suspend fun applyGroupsForEntry(entry: McpServerEntry, groupIds: Set<Long>) {
        val current = getGroupIdsForEntry(entry)
        val toAdd = groupIds - current
        val toRemove = current - groupIds
        when (entry) {
            is McpServerEntry.BuiltinMcpEntry -> {
                toAdd.forEach {
                    builtinAssociationDao.insertAssociation(
                        BuiltinMcpGroupAssociation(groupId = it, builtinMcpName = entry.builtinMcpName)
                    )
                }
                toRemove.forEach {
                    builtinAssociationDao.deleteAssociation(
                        BuiltinMcpGroupAssociation(groupId = it, builtinMcpName = entry.builtinMcpName)
                    )
                }
            }
            is McpServerEntry.HttpServerEntry -> {
                toAdd.forEach {
                    httpMcpGroupAssociationDao.insertAssociation(
                        HttpMcpGroupAssociation(groupId = it, httpMcpId = entry.server.id)
                    )
                }
                toRemove.forEach {
                    httpMcpGroupAssociationDao.deleteAssociation(
                        HttpMcpGroupAssociation(groupId = it, httpMcpId = entry.server.id)
                    )
                }
            }
            is McpServerEntry.ContentProviderEntry -> {
                toAdd.forEach {
                    contentProviderGroupAssociationDao.insertAssociation(
                        ContentProviderMcpGroupAssociation(
                            groupId = it,
                            authority = entry.server.authority
                        )
                    )
                }
                toRemove.forEach {
                    contentProviderGroupAssociationDao.deleteAssociation(
                        ContentProviderMcpGroupAssociation(
                            groupId = it,
                            authority = entry.server.authority
                        )
                    )
                }
            }
        }
    }

    suspend fun addOrUpdateHttpServer(
        server: HttpMcpServerEntity,
        groupIds: Set<Long>
    ): Long {
        return db.useWriterConnection {
            it.withTransaction(Transactor.SQLiteTransactionType.IMMEDIATE) {
                val id = httpMcpServerDao.insertServer(server)
                applyGroupsForEntry(
                    McpServerEntry.HttpServerEntry(server.copy(id = id)),
                    groupIds
                )
                id
            }
        }
    }

    suspend fun deleteHttpServer(server: HttpMcpServerEntity) {
        // Group associations are removed by FK cascade.
        httpMcpServerDao.deleteServer(server)
    }

    suspend fun seedDatabase() {
        val groups = groupDao.getAllFlow().first()
        val defaultGroupId = if (groups.isEmpty()) {
            groupDao.insertGroup(McpSandboxGroupEntity(title = "Default MCP Sandbox"))
        } else {
            groups.first().id
        }

        // Backfill any builtin MCPs missing from the default group. This runs on every startup (not
        // just first launch) so users who upgrade gain builtins added in newer versions (e.g. the
        // calendar tool) — otherwise their existing default group would never include them.
        val existing = builtinAssociationDao.getAssociationsForGroupFlow(defaultGroupId).first()
            .map { it.builtinMcpName }
            .toSet()
        val missing = builtinMcpRepository.getAllServlets()
            .map { it.name }
            .filter { it !in existing }
        if (missing.isNotEmpty()) {
            builtinAssociationDao.insertAssociations(
                missing.map { BuiltinMcpGroupAssociation(groupId = defaultGroupId, builtinMcpName = it) }
            )
        }
    }
}

sealed class McpServerEntry {
    data class HttpServerEntry(val server: HttpMcpServerEntity) : McpServerEntry()
    data class BuiltinMcpEntry(val builtinMcpName: String) : McpServerEntry()

    /** An app on this device, reached over its ContentProvider. */
    data class ContentProviderEntry(val server: ContentProviderMcpServerEntity) : McpServerEntry()
}