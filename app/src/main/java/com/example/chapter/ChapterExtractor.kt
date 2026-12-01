package com.example.chapter

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.inspector.MetadataRetriever
import com.example.model.Chapter
import com.example.model.ChapterExtractionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/**
 * Extracts embedded chapters from MP4, Matroska (MKV/WebM), and Media3 MetadataRetriever streams,
 * then normalizes, validates, deduplicates, and sorts chapters by start timestamp.
 */
class ChapterExtractor(private val context: Context) {

    @OptIn(UnstableApi::class)
    suspend fun extractChapters(
        videoUri: String,
        knownDurationMs: Long = 0L
    ): ChapterExtractionResult = withContext(Dispatchers.IO) {
        val parsedUri = Uri.parse(videoUri)

        // 1. Try direct container parsing via SeekableByteChannel (MP4/MOV and MKV/WebM)
        val containerResult = tryExtractFromContainer(parsedUri, videoUri, knownDurationMs)
        if (containerResult != null && containerResult.chapters.isNotEmpty()) {
            return@withContext containerResult
        }

        // 2. Fallback to Media3 MetadataRetriever for ID3 ChapterFrame / stream metadata
        val media3Chapters = tryExtractWithMedia3(videoUri, knownDurationMs)
        if (media3Chapters.isNotEmpty()) {
            return@withContext ChapterExtractionResult(
                chapters = normalizeChapters(media3Chapters, videoUri, knownDurationMs),
                sourceFormat = "Media3 Metadata",
                hasEmbeddedChapters = true
            )
        }

        return@withContext ChapterExtractionResult(
            chapters = emptyList(),
            sourceFormat = containerResult?.sourceFormat ?: "Unknown",
            hasEmbeddedChapters = false
        )
    }

    private fun tryExtractFromContainer(
        uri: Uri,
        videoUri: String,
        knownDurationMs: Long
    ): ChapterExtractionResult? {
        return try {
            when (uri.scheme) {
                "file", null -> {
                    val path = uri.path ?: return null
                    val file = File(path)
                    if (!file.exists() || !file.canRead()) return null
                    FileInputStream(file).channel.use { channel ->
                        extractChaptersFromChannel(channel, videoUri, knownDurationMs)
                    }
                }
                "content" -> {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        ParcelFileDescriptor.AutoCloseInputStream(pfd).channel.use { channel ->
                            extractChaptersFromChannel(channel, videoUri, knownDurationMs)
                        }
                    }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun extractChaptersFromChannel(
        channel: SeekableByteChannel,
        videoUri: String,
        knownDurationMs: Long = 0L
    ): ChapterExtractionResult = Companion.extractChaptersFromChannel(channel, videoUri, knownDurationMs)

    @OptIn(UnstableApi::class)
    private suspend fun tryExtractWithMedia3(
        videoUri: String,
        knownDurationMs: Long
    ): List<Chapter> {
        return try {
            val mediaItem = MediaItem.fromUri(videoUri)
            MetadataRetriever.Builder(context, mediaItem).build().use { retriever ->
                val trackGroups = retriever.retrieveTrackGroups().await()
                val extracted = mutableListOf<Chapter>()
                for (i in 0 until trackGroups.length) {
                    val group = trackGroups[i]
                    for (j in 0 until group.length) {
                        val metadata: Metadata = group.getFormat(j).metadata ?: continue
                        for (k in 0 until metadata.length()) {
                            val entry = metadata[k]
                            if (entry is ChapterFrame) {
                                val title = extractTitleFromChapterFrame(entry)
                                extracted.add(
                                    Chapter(
                                        id = "id3_${entry.chapterId}_${entry.startTimeMs}",
                                        videoUri = videoUri,
                                        title = title,
                                        startTimeMs = entry.startTimeMs.toLong(),
                                        endTimeMs = if (entry.endTimeMs > entry.startTimeMs) {
                                            entry.endTimeMs.toLong()
                                        } else {
                                            null
                                        },
                                        isManual = false,
                                        orderIndex = extracted.size
                                    )
                                )
                            }
                        }
                    }
                }
                normalizeChapters(extracted, videoUri, knownDurationMs)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @OptIn(UnstableApi::class)
    private fun extractTitleFromChapterFrame(frame: ChapterFrame): String {
        for (i in 0 until frame.subFrameCount) {
            val sub = frame.getSubFrame(i)
            if (sub is TextInformationFrame && sub.values.isNotEmpty()) {
                val value = sub.values.firstOrNull()?.trim()
                if (!value.isNullOrEmpty()) return value
            }
        }
        return frame.chapterId.trim()
    }

    companion object {
        fun extractChaptersFromChannel(
            channel: SeekableByteChannel,
            videoUri: String,
            knownDurationMs: Long = 0L
        ): ChapterExtractionResult {
            if (channel.size() < 8L) {
                return ChapterExtractionResult(emptyList(), "Unknown", false)
            }

            channel.position(0L)
            val header = ByteBuffer.allocate(12)
            val read = channel.read(header)
            if (read < 8) {
                return ChapterExtractionResult(emptyList(), "Unknown", false)
            }
            val bytes = header.array()

            val isMkv = bytes[0] == 0x1A.toByte() &&
                bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() &&
                bytes[3] == 0xA3.toByte()

            val boxTag = String(bytes, 4, 4, Charsets.US_ASCII)
            val isMp4 = boxTag == "ftyp" || boxTag == "moov" || boxTag == "wide" ||
                boxTag == "free" || boxTag == "mdat"

            val format: String
            val rawChapters: List<Chapter>
            when {
                isMkv -> {
                    format = "Matroska (MKV)"
                    rawChapters = MkvChapterParser.parse(channel, videoUri)
                }
                isMp4 -> {
                    format = "MP4 / QuickTime"
                    rawChapters = Mp4ChapterParser.parse(channel, videoUri)
                }
                else -> {
                    format = "Other"
                    rawChapters = emptyList()
                }
            }

            val normalized = normalizeChapters(rawChapters, videoUri, knownDurationMs)
            return ChapterExtractionResult(
                chapters = normalized,
                sourceFormat = format,
                hasEmbeddedChapters = normalized.isNotEmpty()
            )
        }

        /**
         * Validates timestamps, handles missing titles, removes duplicates, and sorts by start time.
         * Does NOT fabricate chapters from video duration.
         */
        fun normalizeChapters(
            rawChapters: List<Chapter>,
            videoUri: String,
            knownDurationMs: Long = 0L
        ): List<Chapter> {
            if (rawChapters.isEmpty()) return emptyList()

            val valid = rawChapters.filter { chapter ->
                chapter.startTimeMs >= 0L &&
                    (knownDurationMs <= 0L || chapter.startTimeMs < knownDurationMs)
            }
            if (valid.isEmpty()) return emptyList()

            val sorted = valid.sortedBy { it.startTimeMs }

            // Remove duplicates: entries sharing the same start timestamp (within 50ms)
            // Keep the entry with the most descriptive non-blank title.
            val deduplicated = mutableListOf<Chapter>()
            for (candidate in sorted) {
                val existingIndex = deduplicated.indexOfLast {
                    kotlin.math.abs(it.startTimeMs - candidate.startTimeMs) <= 50L
                }
                if (existingIndex >= 0) {
                    val existing = deduplicated[existingIndex]
                    if (existing.title.isBlank() && candidate.title.isNotBlank()) {
                        deduplicated[existingIndex] = candidate
                    }
                } else {
                    deduplicated.add(candidate)
                }
            }

            return deduplicated.mapIndexed { index, chapter ->
                val resolvedTitle = chapter.title.trim().ifBlank { "Chapter ${index + 1}" }
                val resolvedEnd = chapter.endTimeMs?.takeIf { it > chapter.startTimeMs }
                    ?: deduplicated.getOrNull(index + 1)?.startTimeMs
                    ?: knownDurationMs.takeIf { it > chapter.startTimeMs }
                chapter.copy(
                    videoUri = videoUri,
                    title = resolvedTitle,
                    endTimeMs = resolvedEnd,
                    orderIndex = index
                )
            }
        }
    }
}
