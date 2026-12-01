package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.Chapter
import com.example.model.TimeFormatter
import com.example.playback.PlaybackStateManager
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ElectricCyan

/**
 * Custom cinema timeline seek bar displaying chapter tick markers directly along the track
 * and showing the hovered chapter title & timestamp while scrubbing.
 */
@Composable
fun ChapterSeekBar(
    currentPositionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    chapters: List<Chapter>,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val liveFraction = (currentPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val displayedFraction = if (isScrubbing) scrubFraction else liveFraction
    val previewMs = (displayedFraction * safeDuration).toLong()
    val previewChapter = remember(previewMs, chapters) {
        val idx = PlaybackStateManager.findActiveChapterIndex(chapters, previewMs)
        chapters.getOrNull(idx)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (isScrubbing) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = buildString {
                            append(TimeFormatter.formatTimestamp(previewMs))
                            if (previewChapter != null) {
                                append("  •  ")
                                append(previewChapter.title)
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag("chapter_seek_bar")
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onSeekTo((frac * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            if (durationMs > 0L) {
                                isScrubbing = true
                                scrubFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            }
                        },
                        onDrag = { change, _ ->
                            if (durationMs > 0L) {
                                change.consume()
                                scrubFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            if (isScrubbing && durationMs > 0L) {
                                onSeekTo((scrubFraction * durationMs).toLong())
                            }
                            isScrubbing = false
                        },
                        onDragCancel = {
                            isScrubbing = false
                        }
                    )
                }
        ) {
            val trackHeight = 4.dp.toPx()
            val centerY = size.height / 2f
            val trackTop = centerY - trackHeight / 2f

            // Background track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.24f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Buffered progress
            if (bufferedFraction > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.42f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width * bufferedFraction, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // Active progress
            drawRoundRect(
                color = ElectricCyan,
                topLeft = Offset(0f, trackTop),
                size = Size(size.width * displayedFraction, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Amber chapter tick markers on the timeline
            if (durationMs > 0L) {
                val tickWidth = 2.5.dp.toPx()
                val tickHeight = 10.dp.toPx()
                chapters.forEach { chapter ->
                    val frac = (chapter.startTimeMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    val x = (frac * size.width).coerceIn(tickWidth, size.width - tickWidth)
                    drawRoundRect(
                        color = CinemaAmber,
                        topLeft = Offset(x - tickWidth / 2f, centerY - tickHeight / 2f),
                        size = Size(tickWidth, tickHeight),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                    )
                }
            }

            // Thumb
            val thumbRadius = if (isScrubbing) 9.dp.toPx() else 7.dp.toPx()
            val thumbX = (size.width * displayedFraction).coerceIn(thumbRadius, size.width - thumbRadius)
            drawCircle(
                color = ElectricCyan.copy(alpha = 0.28f),
                radius = thumbRadius * 1.6f,
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = ElectricCyan,
                radius = thumbRadius * 0.58f,
                center = Offset(thumbX, centerY)
            )
        }
    }
}
