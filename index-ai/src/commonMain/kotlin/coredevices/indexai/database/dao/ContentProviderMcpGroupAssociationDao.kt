package coredevices.indexai.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy.Companion.IGNORE
import androidx.room.Query
import coredevices.indexai.data.entity.mcp_sandbox.ContentProviderMcpGroupAssociation
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentProviderMcpGroupAssociationDao {
    @Insert(onConflict = IGNORE)
    suspend fun insertAssociation(association: ContentProviderMcpGroupAssociation): Long

    @Delete
    suspend fun deleteAssociation(association: ContentProviderMcpGroupAssociation)

    @Query("SELECT * FROM ContentProviderMcpGroupAssociation WHERE groupId = :groupId")
    fun getAssociationsForGroupFlow(groupId: Long): Flow<List<ContentProviderMcpGroupAssociation>>

    @Query("SELECT groupId FROM ContentProviderMcpGroupAssociation WHERE authority = :authority")
    suspend fun getGroupIdsForServer(authority: String): List<Long>
}
