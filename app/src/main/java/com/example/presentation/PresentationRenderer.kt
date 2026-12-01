package com.example.presentation

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.PresentationDocumentInfo
import com.example.model.PresentationFormat

sealed interface PresentationOpenResult {
    data class Success(val session: PresentationSession) : PresentationOpenResult
    data class PasswordRequired(val message: String, val wrongPassword: Boolean = false) : PresentationOpenResult
    data class Error(val message: String, val engineName: String) : PresentationOpenResult
}

interface PresentationSession : AutoCloseable {
    val documentInfo: PresentationDocumentInfo
    suspend fun renderSlide(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap
    suspend fun renderThumbnail(slideIndex: Int, maxWidthPx: Int = 360, maxHeightPx: Int = 220): Bitmap
}

interface PresentationRenderer {
    val engineName: String
    fun isAvailable(): Boolean
    fun supportsFormat(format: PresentationFormat): Boolean
    suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String? = null,
        password: String? = null
    ): PresentationOpenResult
}

internal fun resolvePresentationFormat(
    context: Context,
    uri: Uri,
    fileNameHint: String?
): PresentationFormat {
    val nameFromHint = fileNameHint?.takeIf { it.isNotBlank() }
    val nameFromQuery = if (nameFromHint == null && uri.scheme != "file") {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        }.getOrNull()
    } else null

    val effectiveName = nameFromHint ?: nameFromQuery ?: uri.lastPathSegment
    val mime = if (uri.scheme != "file") {
        runCatching { context.contentResolver.getType(uri) }.getOrNull()
    } else null

    return PresentationFormat.fromFileNameAndMime(effectiveName, mime)
}

internal fun computeTargetRenderSize(
    slideWidthPt: Float,
    slideHeightPt: Float,
    maxWidthPx: Int,
    maxHeightPx: Int
): Pair<Int, Int> {
    val safeW = maxWidthPx.coerceIn(64, 2560)
    val safeH = maxHeightPx.coerceIn(64, 2560)
    val ratio = if (slideWidthPt > 0f && slideHeightPt > 0f) {
        (slideWidthPt / slideHeightPt).coerceIn(0.4f, 3.0f)
    } else {
        16f / 9f
    }

    val widthBasedHeight = (safeW / ratio).toInt().coerceAtLeast(1)
    return if (widthBasedHeight <= safeH) {
        safeW to widthBasedHeight
    } else {
        val heightBasedWidth = (safeH * ratio).toInt().coerceAtLeast(1)
        heightBasedWidth to safeH
    }
}
