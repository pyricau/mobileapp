package coredevices.indexai.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import coredevices.indexai.data.entity.mcp_sandbox.ContentProviderMcpServerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ContentProviderMcpServerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServer(server: ContentProviderMcpServerEntity)

    @Delete
    suspend fun deleteServer(server: ContentProviderMcpServerEntity)

    @Query("DELETE FROM ContentProviderMcpServerEntity WHERE authority = :authority")
    suspend fun deleteByAuthority(authority: String)

    @Query(
        "SELECT * FROM ContentProviderMcpServerEntity WHERE authority IN " +
            "(SELECT authority FROM ContentProviderMcpGroupAssociation WHERE groupId = :groupId)"
    )
    fun getAllByGroupId(groupId: Long): Flow<List<ContentProviderMcpServerEntity>>

    @Query("SELECT * FROM ContentProviderMcpServerEntity")
    fun getAllFlow(): Flow<List<ContentProviderMcpServerEntity>>
}
