package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "presentation_records")
data class PresentationRecordEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val fileName: String = title,
    val format: String = "PPTX",
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val folderName: String = "Internal Storage",
    val folderKey: String = folderName,
    val folderUri: String? = null,
    val relativePath: String = "",
    val volumeName: String = "",
    val mimeType: String? = null,
    val slideCount: Int = 0,
    val lastViewedSlideIndex: Int = 0,
    val lastOpenedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val thumbnailPath: String? = null,
    val cachedSignature: String = "",
    val mediaStoreId: Long? = null,
    val isFromMediaStore: Boolean = false,
    val isNew: Boolean = false,
    val isPasswordProtected: Boolean = false,
    val renderWarning: String? = null
)

@Dao
interface PresentationRecordDao {
    @Query(
        """
        SELECT * FROM presentation_records
        WHERE NOT EXISTS (
            SELECT 1 FROM excluded_folders e
            WHERE presentation_records.folderKey = e.folderKey
               OR presentation_records.folderKey LIKE e.folderKey || '/%'
        )
        ORDER BY CASE WHEN lastOpenedAt > 0 THEN 0 ELSE 1 END, lastOpenedAt DESC, title COLLATE NOCASE ASC
        """
    )
    fun observeAllPresentations(): Flow<List<PresentationRecordEntity>>

    @Query(
        """
        SELECT * FROM presentation_records
        WHERE lastOpenedAt > 0
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE presentation_records.folderKey = e.folderKey
                 OR presentation_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY lastOpenedAt DESC
        LIMIT 30
        """
    )
    fun observeRecentPresentations(): Flow<List<PresentationRecordEntity>>

    @Query(
        """
        SELECT * FROM presentation_records
        WHERE isFavorite = 1
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE presentation_records.folderKey = e.folderKey
                 OR presentation_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun observeFavoritePresentations(): Flow<List<PresentationRecordEntity>>

    @Query("SELECT * FROM presentation_records WHERE uri = :uri LIMIT 1")
    suspend fun getPresentationByUri(uri: String): PresentationRecordEntity?

    @Query("SELECT * FROM presentation_records")
    suspend fun getAllPresentationsSnapshot(): List<PresentationRecordEntity>

    @Query(
        """
        SELECT * FROM presentation_records
        WHERE (slideCount = 0 OR thumbnailPath IS NULL)
          AND isPasswordProtected = 0
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE presentation_records.folderKey = e.folderKey
                 OR presentation_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY lastModifiedMs DESC
        LIMIT :limit
        """
    )
    suspend fun getPresentationsNeedingProbe(limit: Int = 15): List<PresentationRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPresentation(item: PresentationRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPresentations(items: List<PresentationRecordEntity>)

    @Query(
        """
        UPDATE presentation_records
        SET lastViewedSlideIndex = :slideIndex,
            lastOpenedAt = :openedAt,
            slideCount = CASE WHEN :slideCount > 0 THEN :slideCount ELSE slideCount END
        WHERE uri = :uri
        """
    )
    suspend fun updateReadingProgress(uri: String, slideIndex: Int, openedAt: Long, slideCount: Int)

    @Query("UPDATE presentation_records SET isFavorite = :isFavorite WHERE uri = :uri")
    suspend fun updateFavorite(uri: String, isFavorite: Boolean)

    @Query(
        """
        UPDATE presentation_records
        SET slideCount = CASE WHEN :slideCount > 0 THEN :slideCount ELSE slideCount END,
            thumbnailPath = :thumbnailPath,
            cachedSignature = :cachedSignature,
            isPasswordProtected = :isPasswordProtected,
            renderWarning = :renderWarning
        WHERE uri = :uri
        """
    )
    suspend fun updateProbedMetadata(
        uri: String,
        slideCount: Int,
        thumbnailPath: String?,
        cachedSignature: String,
        isPasswordProtected: Boolean,
        renderWarning: String?
    )

    @Query("UPDATE presentation_records SET isNew = 0 WHERE folderKey = :folderKey AND isNew = 1")
    suspend fun markFolderPresentationsSeen(folderKey: String)

    @Query("UPDATE presentation_records SET isNew = 0 WHERE uri = :uri AND isNew = 1")
    suspend fun markPresentationSeen(uri: String)

    @Query("UPDATE presentation_records SET lastViewedSlideIndex = 0, lastOpenedAt = 0")
    suspend fun clearPresentationHistory()

    @Query("DELETE FROM presentation_records WHERE uri = :uri")
    suspend fun deletePresentationByUri(uri: String)

    @Query("DELETE FROM presentation_records WHERE uri IN (:uris)")
    suspend fun deletePresentationsByUris(uris: List<String>)

    @Query("DELETE FROM presentation_records WHERE folderUri = :folderUri")
    suspend fun deletePresentationsForFolder(folderUri: String)
}
