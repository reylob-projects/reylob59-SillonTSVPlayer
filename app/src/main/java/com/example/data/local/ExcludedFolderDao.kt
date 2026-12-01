package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "excluded_folders")
data class ExcludedFolderEntity(
    @PrimaryKey val folderKey: String,
    val displayName: String,
    val excludedAt: Long = System.currentTimeMillis()
)

@Dao
interface ExcludedFolderDao {
    @Query("SELECT * FROM excluded_folders ORDER BY excludedAt DESC")
    fun observeExcludedFolders(): Flow<List<ExcludedFolderEntity>>

    @Query("SELECT folderKey FROM excluded_folders")
    suspend fun getExcludedFolderKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun excludeFolder(folder: ExcludedFolderEntity)

    @Query("DELETE FROM excluded_folders WHERE folderKey = :folderKey")
    suspend fun restoreFolder(folderKey: String)

    @Query("DELETE FROM excluded_folders")
    suspend fun clearAll()
}
