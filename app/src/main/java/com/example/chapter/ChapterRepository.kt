package com.example.chapter

import com.example.data.local.ManualChapterDao
import com.example.data.local.ManualChapterEntity
import com.example.data.local.VideoRecordDao
import com.example.model.Chapter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.abs

class ChapterRepository(
    private val chapterExtractor: ChapterExtractor,
    private val manualChapterDao: ManualChapterDao,
    private val videoRecordDao: VideoRecordDao
) {
    private val embeddedCache = MutableStateFlow<Map<String, List<Chapter>>>(emptyMap())
    private val hasEmbeddedMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val manualMutex = Mutex()

    suspend fun loadChaptersForVideo(videoUri: String, durationMs: Long = 0L): List<Chapter> {
        val result = chapterExtractor.extractChapters(videoUri, durationMs)
        embeddedCache.value = embeddedCache.value + (videoUri to result.chapters)
        hasEmbeddedMap.value = hasEmbeddedMap.value + (videoUri to result.hasEmbeddedChapters)

        val manualEntities = deduplicateManualEntities(manualChapterDao.getChaptersForVideo(videoUri))
        videoRecordDao.updateChapterCount(videoUri, result.chapters.size + manualEntities.size)
        return mergeChapters(result.chapters, manualEntities, videoUri, durationMs)
    }

    fun observeChapters(videoUri: String, durationMs: Long = 0L): Flow<Pair<List<Chapter>, Boolean>> {
        return combine(
            embeddedCache,
            hasEmbeddedMap,
            manualChapterDao.observeChaptersForVideo(videoUri)
        ) { embeddedByUri, hasEmbeddedByUri, manualEntities ->
            val embedded = embeddedByUri[videoUri].orEmpty()
            val hasEmbedded = hasEmbeddedByUri[videoUri] ?: false
            val merged = mergeChapters(embedded, manualEntities, videoUri, durationMs)
            merged to hasEmbedded
        }
    }

    suspend fun addManualChapter(
        videoUri: String,
        title: String,
        startTimeMs: Long,
        durationMs: Long = 0L
    ): Chapter = manualMutex.withLock {
        val normalizedStart = startTimeMs.coerceAtLeast(0L)
        val cleanTitle = title.trim().ifBlank { "Chapter" }
        val existing = manualChapterDao.getChaptersForVideo(videoUri)

        val matchingDuplicates = existing.filter { candidate ->
            isDuplicateBookmark(
                firstStartMs = candidate.startTimeMs,
                firstTitle = candidate.title,
                secondStartMs = normalizedStart,
                secondTitle = cleanTitle
            )
        }

        val targetId = matchingDuplicates.maxByOrNull { it.createdAt }?.id ?: "manual_${UUID.randomUUID()}"
        val staleIds = matchingDuplicates.filter { it.id != targetId }.map { it.id }
        if (staleIds.isNotEmpty()) {
            manualChapterDao.deleteChaptersByIds(staleIds)
        }

        val entity = ManualChapterEntity(
            id = targetId,
            videoUri = videoUri,
            title = cleanTitle,
            startTimeMs = normalizedStart,
            createdAt = System.currentTimeMillis()
        )
        manualChapterDao.upsertChapter(entity)

        val embeddedCount = embeddedCache.value[videoUri]?.size ?: 0
        val manualCount = deduplicateManualEntities(manualChapterDao.getChaptersForVideo(videoUri)).size
        videoRecordDao.updateChapterCount(videoUri, embeddedCount + manualCount)

        Chapter(
            id = entity.id,
            videoUri = entity.videoUri,
            title = entity.title,
            startTimeMs = entity.startTimeMs,
            endTimeMs = durationMs.takeIf { it > entity.startTimeMs },
            isManual = true
        )
    }

    suspend fun deleteManualChapter(videoUri: String, chapterId: String) = manualMutex.withLock {
        manualChapterDao.deleteChapterById(chapterId)
        val embeddedCount = embeddedCache.value[videoUri]?.size ?: 0
        val manualCount = deduplicateManualEntities(manualChapterDao.getChaptersForVideo(videoUri)).size
        videoRecordDao.updateChapterCount(videoUri, embeddedCount + manualCount)
    }

    private fun mergeChapters(
        embedded: List<Chapter>,
        manualEntities: List<ManualChapterEntity>,
        videoUri: String,
        durationMs: Long
    ): List<Chapter> {
        val manual = deduplicateManualEntities(manualEntities).map { entity ->
            Chapter(
                id = entity.id,
                videoUri = entity.videoUri,
                title = entity.title,
                startTimeMs = entity.startTimeMs,
                endTimeMs = entity.endTimeMs,
                isManual = true
            )
        }
        val combined = (embedded + manual).sortedBy { it.startTimeMs }
        return combined.mapIndexed { index, chapter ->
            val nextStart = combined.getOrNull(index + 1)?.startTimeMs
            val resolvedEnd = chapter.endTimeMs?.takeIf { it > chapter.startTimeMs }
                ?: nextStart
                ?: durationMs.takeIf { it > chapter.startTimeMs }
            chapter.copy(
                videoUri = videoUri,
                endTimeMs = resolvedEnd,
                orderIndex = index
            )
        }
    }

    private fun deduplicateManualEntities(
        entities: List<ManualChapterEntity>
    ): List<ManualChapterEntity> {
        if (entities.size <= 1) return entities
        val sorted = entities.sortedWith(
            compareBy<ManualChapterEntity> { it.startTimeMs }
                .thenByDescending { it.createdAt }
        )
        val result = mutableListOf<ManualChapterEntity>()
        for (entity in sorted) {
            val prevIndex = result.indexOfLast { existing ->
                isDuplicateBookmark(
                    firstStartMs = existing.startTimeMs,
                    firstTitle = existing.title,
                    secondStartMs = entity.startTimeMs,
                    secondTitle = entity.title
                )
            }
            if (prevIndex >= 0) {
                if (entity.createdAt > result[prevIndex].createdAt) {
                    result[prevIndex] = entity
                }
            } else {
                result.add(entity)
            }
        }
        return result
    }

    private fun isDuplicateBookmark(
        firstStartMs: Long,
        firstTitle: String,
        secondStartMs: Long,
        secondTitle: String
    ): Boolean {
        val deltaMs = abs(firstStartMs - secondStartMs)
        return deltaMs <= DUPLICATE_TIMESTAMP_THRESHOLD_MS ||
            (firstTitle.equals(secondTitle, ignoreCase = true) && deltaMs <= SAME_TITLE_TIMESTAMP_THRESHOLD_MS)
    }

    companion object {
        const val DUPLICATE_TIMESTAMP_THRESHOLD_MS = 500L
        const val SAME_TITLE_TIMESTAMP_THRESHOLD_MS = 1000L
    }
}
