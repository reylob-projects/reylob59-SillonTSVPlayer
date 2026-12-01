package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.PresentationFormat
import com.example.model.PresentationItem
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ContinueReadingCard(
    presentation: PresentationItem,
    onResume: () -> Unit
) {
    val total = presentation.slideCount.coerceAtLeast(1)
    val slideNumber = (presentation.lastViewedSlideIndex + 1).coerceIn(1, total)
    val progress = if (presentation.slideCount > 0) {
        (slideNumber.toFloat() / presentation.slideCount.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onResume)
            .testTag("continue_reading_card"),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, CinemaAmber.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = CinemaAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "CONTINUE READING",
                    style = MaterialTheme.typography.labelSmall,
                    color = CinemaAmber
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = presentation.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (presentation.slideCount > 0) {
                            "Resume at Slide $slideNumber of ${presentation.slideCount}"
                        } else {
                            "Resume ${presentation.format.label} presentation"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricCyan
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Surface(
                    color = CinemaAmber,
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Open presentation",
                            tint = Color.Black,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Open",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.Black
                        )
                    }
                }
            }
            if (progress > 0f) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50)),
                    color = CinemaAmber,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }
        }
    }
}

@Composable
fun PresentationLibraryRow(
    presentation: PresentationItem,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val thumbnail by produceState<ImageBitmap?>(
        initialValue = null,
        presentation.uri,
        presentation.thumbnailPath,
        presentation.cachedSignature
    ) {
        val path = presentation.thumbnailPath
        value = if (!path.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(path)
                    if (f.exists() && f.length() > 0L) {
                        BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
                    } else null
                }.getOrNull()
            }
        } else null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("presentation_card_${presentation.title}"),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 60.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF281D12), Color(0xFF1E2633))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbnail
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "${presentation.title} first slide preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Slideshow,
                        contentDescription = "${presentation.format.label} presentation",
                        tint = CinemaAmber,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Bottom-end slide count pill
                if (presentation.slideCount > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = "${presentation.slideCount} sl",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }

                // Top-start format badge to clearly distinguish presentations from videos
                Surface(
                    color = formatBadgeColor(presentation.format),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                ) {
                    Text(
                        text = presentation.format.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.Black,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = presentation.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val sizeLabel = formatReadableSize(presentation.sizeBytes)
                val dateLabel = formatShortDate(presentation.lastModifiedMs)
                val subtitleLine = buildString {
                    append(presentation.folderName)
                    if (sizeLabel.isNotEmpty()) append(" • $sizeLabel")
                    if (dateLabel.isNotEmpty()) append(" • $dateLabel")
                }
                Text(
                    text = subtitleLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = AmberContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "SLIDES",
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaAmber,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (presentation.slideCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "${presentation.slideCount} slides",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (presentation.lastOpenedAt > 0L && presentation.slideCount > 0) {
                        Surface(
                            color = CyanContainer,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "Slide ${(presentation.lastViewedSlideIndex + 1).coerceIn(1, presentation.slideCount)}/${presentation.slideCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (presentation.isPasswordProtected) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Password protected",
                            tint = CinemaAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                if (presentation.lastOpenedAt > 0L && presentation.slideCount > 0) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val progress = ((presentation.lastViewedSlideIndex + 1).toFloat() /
                        presentation.slideCount.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(50)),
                        color = CinemaAmber,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.testTag("presentation_favorite_toggle_${presentation.title}")
            ) {
                Icon(
                    imageVector = if (presentation.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(R.string.cd_favorite),
                    tint = if (presentation.isFavorite) CinemaAmber else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun EmptyPresentationsHero(
    isScanning: Boolean,
    filterLabel: String,
    onRefreshLibrary: () -> Unit,
    onOpenDeck: () -> Unit,
    onAddFolder: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("empty_presentations_card")
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = AmberContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Slideshow,
                            contentDescription = null,
                            tint = CinemaAmber,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = if (isScanning) {
                            "Scanning for Presentations..."
                        } else {
                            "No $filterLabel Presentations Found"
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Supports .pptx, .ppt, .ppsx, .pps, and .odp",
                        style = MaterialTheme.typography.labelMedium,
                        color = CinemaAmber
                    )
                }
            }
            Text(
                text = "Presentations in Downloads, Documents, and SD storage are indexed automatically when accessible. Add a folder once via Storage Access Framework to keep any Downloads, Documents, or USB folder synced.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenDeck,
                    modifier = Modifier.testTag("empty_open_deck_button")
                ) {
                    Text("Open Deck")
                }
                OutlinedButton(onClick = onAddFolder) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Folder")
                }
                TextButton(onClick = onRefreshLibrary) {
                    Text("Rescan")
                }
            }
        }
    }
}

private fun formatBadgeColor(format: PresentationFormat): Color = when (format) {
    PresentationFormat.PPTX, PresentationFormat.PPSX -> Color(0xFFFFB347)
    PresentationFormat.PPT, PresentationFormat.PPS -> Color(0xFFFF8A65)
    PresentationFormat.ODP -> Color(0xFF4DD0E1)
    PresentationFormat.UNKNOWN -> Color(0xFFB0BEC5)
}
