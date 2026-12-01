package com.example.model

data class Chapter(
    val id: String,
    val videoUri: String,
    val title: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val isManual: Boolean = false,
    val orderIndex: Int = 0
)

data class ChapterExtractionResult(
    val chapters: List<Chapter>,
    val sourceFormat: String,
    val hasEmbeddedChapters: Boolean,
    val errorMessage: String? = null
)

object TimeFormatter {
    fun formatTimestamp(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }
}
