package com.example.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.util.UnstableApi
import com.example.ui.theme.EmeraldCast

/**
 * Renders Media3's Compose [MediaRouteButton] when Google Cast SDK is available on the device,
 * or a clear informational Cast indicator if Play Services Cast is unavailable.
 */
@OptIn(UnstableApi::class)
@Composable
fun CastActionButton(
    isCastSdkAvailable: Boolean,
    isCasting: Boolean,
    onUnavailableClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isCastSdkAvailable) {
        MediaRouteButton(
            modifier = modifier
                .size(48.dp)
                .testTag("cast_route_button")
        )
    } else {
        IconButton(
            onClick = onUnavailableClick,
            modifier = modifier.testTag("cast_unavailable_button")
        ) {
            Icon(
                imageVector = if (isCasting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                contentDescription = "Cast to TV",
                tint = if (isCasting) EmeraldCast else Color.White.copy(alpha = 0.65f)
            )
        }
    }
}
