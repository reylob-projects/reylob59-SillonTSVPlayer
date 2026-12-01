package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.Chapter
import com.example.model.TimeFormatter
import com.example.ui.theme.ActiveChapterSurface
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast

/**
 * Permanent docked chapter navigation sidebar.
 * Remains visible during portrait, landscape, casting, and external-display playback.
 */
@Composable
fun ChapterSidebar(
    chapters: List<Chapter>,
    activeChapterIndex: Int,
    hasEmbeddedChapters: Boolean,
    currentPositionMs: Long,
    isPlaying: Boolean,
    isCasting: Boolean,
    castDeviceName: String?,
    isLandscapeLayout: Boolean,
    onSelectChapter: (Chapter) -> Unit,
    onAddManualChapter: (title: String, timestampMs: Long) -> Unit,
    onDeleteManualChapter: (String) -> Unit,
    onHideSidebar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var pendingDialogTimestampMs by remember { mutableStateOf<Long?>(null) }

    // Scroll active chapter into view when chapter selection or playback advances
    LaunchedEffect(activeChapterIndex, chapters.size) {
        if (activeChapterIndex in chapters.indices) {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (activeChapterIndex !in visibleIndices) {
                listState.animateScrollToItem(
                    index = (activeChapterIndex - 1).coerceAtLeast(0)
                )
            }
        }
    }

    Surface(
        modifier = modifier.testTag("chapter_sidebar"),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sidebar Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CyanContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ListAlt,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Chapters",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (chapters.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = chapters.size.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        if (isCasting && !castDeviceName.isNullOrBlank()) {
                            Text(
                                text = "TV • $castDeviceName",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldCast,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (chapters.isNotEmpty()) {
                            Text(
                                text = if (hasEmbeddedChapters) "Embedded" else "Bookmarks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (pendingDialogTimestampMs == null) {
                                pendingDialogTimestampMs = currentPositionMs
                            }
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("add_manual_chapter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.cd_add_chapter),
                            tint = CinemaAmber,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onHideSidebar,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("hide_sidebar_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = stringResource(R.string.cd_toggle_sidebar),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            if (chapters.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = stringResource(R.string.no_embedded_chapters),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("no_chapters_text")
                        )
                        Text(
                            text = "Add manual chapter markers to jump directly to key moments.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = {
                                if (pendingDialogTimestampMs == null) {
                                    pendingDialogTimestampMs = currentPositionMs
                                }
                            },
                            modifier = Modifier.testTag("empty_add_chapter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mark at ${TimeFormatter.formatTimestamp(currentPositionMs)}")
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("chapter_list"),
                    contentPadding = PaddingValues(
                        horizontal = 8.dp,
                        vertical = if (isLandscapeLayout) 8.dp else 6.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = chapters,
                        key = { _, chapter -> chapter.id }
                    ) { index, chapter ->
                        val isActive = index == activeChapterIndex
                        ChapterRowItem(
                            index = index,
                            chapter = chapter,
                            isActive = isActive,
                            isPlaying = isPlaying,
                            onClick = { onSelectChapter(chapter) },
                            onDeleteManual = if (chapter.isManual) {
                                { onDeleteManualChapter(chapter.id) }
                            } else null
                        )
                    }
                }
            }
        }
    }

    val dialogTimestampMs = pendingDialogTimestampMs
    if (dialogTimestampMs != null) {
        AddManualChapterDialog(
            defaultTimestampMs = dialogTimestampMs,
            suggestedNumber = chapters.size + 1,
            onDismiss = { pendingDialogTimestampMs = null },
            onConfirm = { title, timestampMs ->
                pendingDialogTimestampMs = null
                onAddManualChapter(title, timestampMs)
            }
        )
    }
}

@Composable
private fun ChapterRowItem(
    index: Int,
    chapter: Chapter,
    isActive: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onDeleteManual: (() -> Unit)?
) {
    val containerColor by animateColorAsState(
        targetValue = if (isActive) ActiveChapterSurface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chapterRowBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) ElectricCyan.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "chapterRowBorder"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("chapter_item_$index"),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (isActive) 1.dp else 0.5.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Active chapter bar
            if (isActive) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(26.dp)
                        .clip(CircleShape)
                        .background(ElectricCyan)
                )
            }

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isActive) ElectricCyan else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isActive) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = "Active chapter",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                } else {
                    Text(
                        text = String.format("%02d", index + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 1.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isActive) ElectricCyan else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = TimeFormatter.formatTimestamp(chapter.startTimeMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (chapter.endTimeMs != null && chapter.endTimeMs > chapter.startTimeMs) {
                        val segDuration = chapter.endTimeMs - chapter.startTimeMs
                        Text(
                            text = "• ${TimeFormatter.formatTimestamp(segDuration)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (chapter.isManual) {
                        Surface(
                            color = AmberContainer,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "Manual",
                                style = MaterialTheme.typography.labelSmall,
                                color = CinemaAmber,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            if (onDeleteManual != null) {
                IconButton(
                    onClick = onDeleteManual,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete manual chapter",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddManualChapterDialog(
    defaultTimestampMs: Long,
    suggestedNumber: Int,
    onDismiss: () -> Unit,
    onConfirm: (title: String, timestampMs: Long) -> Unit
) {
    var title by remember(defaultTimestampMs) { mutableStateOf("Bookmark $suggestedNumber") }
    var hasSubmitted by remember(defaultTimestampMs) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Chapter Bookmark") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Timestamp: ${TimeFormatter.formatTimestamp(defaultTimestampMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricCyan
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Chapter Title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_chapter_title_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!hasSubmitted && title.isNotBlank()) {
                        hasSubmitted = true
                        onConfirm(title.trim(), defaultTimestampMs)
                    }
                },
                enabled = !hasSubmitted && title.isNotBlank(),
                modifier = Modifier.testTag("confirm_add_chapter_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
