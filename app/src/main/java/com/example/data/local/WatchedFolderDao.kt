package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "watched_folders")
data class WatchedFolderEntity(
    @PrimaryKey val uri: String,
    val displayName: String,
    val addedAt: Long = System.currentTimeMillis(),
    val videoCount: Int = 0
)

@Dao
interface WatchedFolderDao {
    @Query("SELECT * FROM watched_folders ORDER BY addedAt DESC")
    fun observeFolders(): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders")
    suspend fun getAllFolders(): List<WatchedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: WatchedFolderEntity)

    @Query("DELETE FROM watched_folders WHERE uri = :uri")
    suspend fun deleteFolder(uri: String)
}
