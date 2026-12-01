package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.SlideInfo
import com.example.ui.theme.ActiveChapterSurface
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast

/**
 * Permanent docked slide thumbnail navigation sidebar for [PresentationReaderScreen].
 * Mirrors [ChapterSidebar] layout & behavior while displaying rendered PowerPoint slide thumbnails.
 */
@Composable
fun SlideThumbnailSidebar(
    deckUri: String,
    slides: List<SlideInfo>,
    currentSlideIndex: Int,
    slideAspectRatio: Float,
    isCasting: Boolean,
    castDeviceName: String?,
    isExternalDisplayActive: Boolean,
    externalDisplayName: String?,
    isLandscapeLayout: Boolean,
    loadThumbnail: suspend (Int) -> Bitmap?,
    onSelectSlide: (Int) -> Unit,
    onHideSidebar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()

    LaunchedEffect(currentSlideIndex, slides.size) {
        if (currentSlideIndex in slides.indices) {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            if (currentSlideIndex !in visibleIndices) {
                listState.animateScrollToItem(
                    index = (currentSlideIndex - 1).coerceAtLeast(0)
                )
            }
        }
    }

    Surface(
        modifier = modifier.testTag("slide_thumbnail_sidebar"),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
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
                            .background(AmberContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Slideshow,
                            contentDescription = null,
                            tint = CinemaAmber,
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
                                text = "Slides",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (slides.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = "${currentSlideIndex + 1}/${slides.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaAmber,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        when {
                            isCasting && !castDeviceName.isNullOrBlank() -> {
                                Text(
                                    text = "Cast • $castDeviceName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldCast,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            isExternalDisplayActive && !externalDisplayName.isNullOrBlank() -> {
                                Text(
                                    text = "HDMI • $externalDisplayName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldCast,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            slides.isNotEmpty() -> {
                                Text(
                                    text = "Tap slide to jump",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onHideSidebar,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("hide_presentation_sidebar_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VisibilityOff,
                        contentDescription = "Hide slide sidebar",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            if (slides.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Loading slide previews...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("slide_thumbnail_list"),
                    contentPadding = PaddingValues(
                        horizontal = 8.dp,
                        vertical = if (isLandscapeLayout) 8.dp else 6.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = slides,
                        key = { _, slide -> "${deckUri}_slide_${slide.index}" }
                    ) { index, slide ->
                        val isActive = index == currentSlideIndex
                        SlideThumbnailRowItem(
                            deckUri = deckUri,
                            slide = slide,
                            isActive = isActive,
                            slideAspectRatio = slideAspectRatio,
                            loadThumbnail = loadThumbnail,
                            onClick = { onSelectSlide(slide.index) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideThumbnailRowItem(
    deckUri: String,
    slide: SlideInfo,
    isActive: Boolean,
    slideAspectRatio: Float,
    loadThumbnail: suspend (Int) -> Bitmap?,
    onClick: () -> Unit
) {
    val thumbnail by produceState<ImageBitmap?>(
        initialValue = null,
        deckUri,
        slide.index
    ) {
        value = loadThumbnail(slide.index)?.asImageBitmap()
    }

    val containerColor by animateColorAsState(
        targetValue = if (isActive) {
            ActiveChapterSurface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "slideThumbBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) {
            CinemaAmber.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "slideThumbBorder"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("slide_thumb_item_${slide.index}"),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (isActive) 1.5.dp else 0.5.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isActive) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(CinemaAmber)
                )
            }

            // Thumbnail Preview Box
            Box(
                modifier = Modifier
                    .width(76.dp)
                    .aspectRatio(slideAspectRatio.coerceIn(1.1f, 2.0f))
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF141923)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbnail
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Slide ${slide.index + 1} thumbnail",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "${slide.index + 1}",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isActive) CinemaAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (isActive) CinemaAmber else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = String.format("%02d", slide.index + 1),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isActive) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                    if (!slide.notes.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = "Has speaker notes",
                            tint = ElectricCyan,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Text(
                    text = slide.title?.takeIf { it.isNotBlank() } ?: "Slide ${slide.index + 1}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isActive) CinemaAmber else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
