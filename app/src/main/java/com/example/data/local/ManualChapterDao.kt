package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "manual_chapters",
    indices = [Index(value = ["videoUri"])]
)
data class ManualChapterEntity(
    @PrimaryKey val id: String,
    val videoUri: String,
    val title: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface ManualChapterDao {
    @Query("SELECT * FROM manual_chapters WHERE videoUri = :videoUri ORDER BY startTimeMs ASC")
    fun observeChaptersForVideo(videoUri: String): Flow<List<ManualChapterEntity>>

    @Query("SELECT * FROM manual_chapters WHERE videoUri = :videoUri ORDER BY startTimeMs ASC")
    suspend fun getChaptersForVideo(videoUri: String): List<ManualChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapter(chapter: ManualChapterEntity)

    @Query("DELETE FROM manual_chapters WHERE id = :id")
    suspend fun deleteChapterById(id: String)

    @Query("DELETE FROM manual_chapters WHERE id IN (:ids)")
    suspend fun deleteChaptersByIds(ids: List<String>)

    @Query("DELETE FROM manual_chapters WHERE videoUri = :videoUri")
    suspend fun deleteChaptersForVideo(videoUri: String)
}
