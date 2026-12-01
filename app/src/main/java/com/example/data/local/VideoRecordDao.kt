package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "video_records")
data class VideoRecordEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val fileName: String = title,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val dateAddedMs: Long = 0L,
    val folderName: String = "Internal Storage",
    val folderKey: String = folderName,
    val folderUri: String? = null,
    val relativePath: String = "",
    val volumeName: String = "",
    val mimeType: String? = null,
    val lastPositionMs: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val chapterCount: Int = 0,
    val externalSubtitleUri: String? = null,
    val mediaStoreId: Long? = null,
    val isFromMediaStore: Boolean = false,
    val chaptersProbed: Boolean = false,
    val isNew: Boolean = false
)

@Dao
interface VideoRecordDao {
    @Query(
        """
        SELECT * FROM video_records
        WHERE NOT EXISTS (
            SELECT 1 FROM excluded_folders e
            WHERE video_records.folderKey = e.folderKey
               OR video_records.folderKey LIKE e.folderKey || '/%'
        )
        ORDER BY CASE WHEN lastPlayedAt > 0 THEN 0 ELSE 1 END, lastPlayedAt DESC, title COLLATE NOCASE ASC
        """
    )
    fun observeAllVideos(): Flow<List<VideoRecordEntity>>

    @Query(
        """
        SELECT * FROM video_records
        WHERE lastPlayedAt > 0
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE video_records.folderKey = e.folderKey
                 OR video_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY lastPlayedAt DESC
        LIMIT 30
        """
    )
    fun observeRecentVideos(): Flow<List<VideoRecordEntity>>

    @Query(
        """
        SELECT * FROM video_records
        WHERE isFavorite = 1
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE video_records.folderKey = e.folderKey
                 OR video_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun observeFavoriteVideos(): Flow<List<VideoRecordEntity>>

    @Query("SELECT * FROM video_records WHERE uri = :uri LIMIT 1")
    suspend fun getVideoByUri(uri: String): VideoRecordEntity?

    @Query("SELECT * FROM video_records")
    suspend fun getAllVideosSnapshot(): List<VideoRecordEntity>

    @Query("SELECT * FROM video_records WHERE isFromMediaStore = 1")
    suspend fun getMediaStoreVideosSnapshot(): List<VideoRecordEntity>

    @Query(
        """
        SELECT * FROM video_records
        WHERE chaptersProbed = 0
          AND NOT EXISTS (
              SELECT 1 FROM excluded_folders e
              WHERE video_records.folderKey = e.folderKey
                 OR video_records.folderKey LIKE e.folderKey || '/%'
          )
        ORDER BY dateAddedMs DESC
        LIMIT :limit
        """
    )
    suspend fun getVideosNeedingChapterProbe(limit: Int = 50): List<VideoRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideo(video: VideoRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideos(videos: List<VideoRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertVideosIgnore(videos: List<VideoRecordEntity>)

    @Query("UPDATE video_records SET lastPositionMs = :positionMs, lastPlayedAt = :playedAt, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END WHERE uri = :uri")
    suspend fun updatePlaybackProgress(uri: String, positionMs: Long, playedAt: Long, durationMs: Long)

    @Query("UPDATE video_records SET isFavorite = :isFavorite WHERE uri = :uri")
    suspend fun updateFavorite(uri: String, isFavorite: Boolean)

    @Query("UPDATE video_records SET chapterCount = :chapterCount, chaptersProbed = 1 WHERE uri = :uri")
    suspend fun updateChapterCount(uri: String, chapterCount: Int)

    @Query(
        """
        UPDATE video_records
        SET chapterCount = :chapterCount,
            chaptersProbed = 1,
            width = CASE WHEN :width > 0 THEN :width ELSE width END,
            height = CASE WHEN :height > 0 THEN :height ELSE height END,
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END
        WHERE uri = :uri
        """
    )
    suspend fun updateProbedMetadata(
        uri: String,
        chapterCount: Int,
        width: Int,
        height: Int,
        durationMs: Long
    )

    @Query("UPDATE video_records SET width = :width, height = :height, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END WHERE uri = :uri")
    suspend fun updateVideoSpecs(uri: String, width: Int, height: Int, durationMs: Long)

    @Query("UPDATE video_records SET externalSubtitleUri = :subtitleUri WHERE uri = :uri")
    suspend fun updateExternalSubtitle(uri: String, subtitleUri: String?)

    @Query("UPDATE video_records SET isNew = 0 WHERE folderKey = :folderKey AND isNew = 1")
    suspend fun markFolderSeen(folderKey: String)

    @Query("UPDATE video_records SET isNew = 0 WHERE uri = :uri AND isNew = 1")
    suspend fun markVideoSeen(uri: String)

    @Query("UPDATE video_records SET lastPositionMs = 0, lastPlayedAt = 0")
    suspend fun clearPlaybackHistory()

    @Query("DELETE FROM video_records WHERE uri = :uri")
    suspend fun deleteVideoByUri(uri: String)

    @Query("DELETE FROM video_records WHERE uri IN (:uris)")
    suspend fun deleteVideosByUris(uris: List<String>)

    @Query("DELETE FROM video_records WHERE folderUri = :folderUri")
    suspend fun deleteVideosForFolder(folderUri: String)
}
