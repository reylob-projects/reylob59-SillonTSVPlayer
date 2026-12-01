package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ExcludedFolder
import com.example.model.PlayerSettings
import com.example.model.PresentationEnginePreference
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldCast
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: PlayerSettings,
    excludedFolders: List<ExcludedFolder> = emptyList(),
    onBack: () -> Unit,
    onToggleShowSidebar: (Boolean) -> Unit,
    onToggleRememberPosition: (Boolean) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onToggleGestureControls: (Boolean) -> Unit,
    onToggleAutoExternalDisplay: (Boolean) -> Unit,
    onSelectDoubleTapSeconds: (Int) -> Unit,
    onSelectDefaultSpeed: (Float) -> Unit,
    onSaveCastReceiverId: (String) -> Unit,
    onRestoreExcludedFolder: (String) -> Unit = {},
    onClearHistory: () -> Unit,
    onToggleShowPresentationSidebar: (Boolean) -> Unit = {},
    onSelectSlideshowIntervalSeconds: (Int) -> Unit = {},
    onSelectPresentationEngine: (PresentationEnginePreference) -> Unit = {}
) {
    var receiverIdInput by remember(settings.castReceiverAppId) {
        mutableStateOf(settings.castReceiverAppId)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()



    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = { Text("Settings") }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SettingsSectionCard(title = "Chapter Sidebar") {
                    SettingSwitchRow(
                        title = "Show Chapter Sidebar",
                        subtitle = "Keep chapters docked permanently below video in portrait and on the right in landscape.",
                        checked = settings.showChapterSidebar,
                        onCheckedChange = onToggleShowSidebar,
                        testTag = "setting_show_sidebar_switch"
                    )
                }

                SettingsSectionCard(title = "PowerPoint Presentation Reader") {
                    SettingSwitchRow(
                        title = "Show Slide Thumbnail Sidebar",
                        subtitle = "Keep slide thumbnails docked permanently below slides in portrait and on the right in landscape.",
                        checked = settings.showPresentationSidebar,
                        onCheckedChange = onToggleShowPresentationSidebar,
                        testTag = "setting_show_presentation_sidebar_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Slideshow Auto-Advance Interval", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Presentations always open in manual mode; tap Play when ready to auto-advance.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(3, 5, 10, 15, 30).forEach { sec ->
                                FilterChip(
                                    selected = settings.slideshowIntervalSeconds == sec,
                                    onClick = { onSelectSlideshowIntervalSeconds(sec) },
                                    label = { Text("${sec}s") },
                                    modifier = Modifier.testTag("setting_slideshow_interval_$sec")
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Slide Rendering Engine", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "@aiden0z/pptx-renderer renders full-fidelity PPTX/PPSX slides locally without watermarks. Offline Canvas Fallback renders direct vector/canvas fallbacks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PresentationEnginePreference.entries.forEach { pref ->
                                FilterChip(
                                    selected = settings.presentationEnginePreference == pref,
                                    onClick = { onSelectPresentationEngine(pref) },
                                    label = { Text(pref.label) },
                                    modifier = Modifier.testTag("setting_engine_${pref.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                SettingsSectionCard(title = "Playback & Controls") {
                    SettingSwitchRow(
                        title = "Remember Playback Position",
                        subtitle = "Resume videos and presentations where you left off.",
                        checked = settings.rememberPlaybackPosition,
                        onCheckedChange = onToggleRememberPosition,
                        testTag = "setting_remember_position_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingSwitchRow(
                        title = "Auto-Play Next Video",
                        subtitle = "Continue to the next item in the active folder or playlist.",
                        checked = settings.autoPlayNext,
                        onCheckedChange = onToggleAutoPlayNext,
                        testTag = "setting_autoplay_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    SettingSwitchRow(
                        title = "Touch Gestures",
                        subtitle = "Swipe left for brightness, right for volume, horizontal for seek, double-tap to skip.",
                        checked = settings.gestureControlsEnabled,
                        onCheckedChange = onToggleGestureControls,
                        testTag = "setting_gestures_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Double-Tap Seek Interval", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5, 10, 15, 30).forEach { sec ->
                                FilterChip(
                                    selected = settings.doubleTapSeekSeconds == sec,
                                    onClick = { onSelectDoubleTapSeconds(sec) },
                                    label = { Text("${sec}s") }
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Default Playback Speed", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                                FilterChip(
                                    selected = kotlin.math.abs(settings.defaultPlaybackSpeed - spd) < 0.05f,
                                    onClick = { onSelectDefaultSpeed(spd) },
                                    label = { Text("${spd}x") }
                                )
                            }
                        }
                    }
                }

                SettingsSectionCard(title = "Library Scanning & Excluded Folders") {
                    Text(
                        text = "SillonTSV automatically scans shared storage and accessible SD cards via Android MediaStore while respecting .nomedia and hidden directories.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    if (excludedFolders.isEmpty()) {
                        Text(
                            text = "No folders excluded. You can exclude unwanted folders from the Folders tab.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        excludedFolders.forEach { folder ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOff,
                                        contentDescription = null,
                                        tint = CinemaAmber
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = folder.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = { onRestoreExcludedFolder(folder.folderKey) },
                                    modifier = Modifier.testTag("restore_excluded_${folder.displayName}")
                                ) {
                                    Text("Restore", color = ElectricCyan)
                                }
                            }
                        }
                    }
                }

                SettingsSectionCard(title = "External Display & Google Cast") {
                    SettingSwitchRow(
                        title = "Auto-Present on External Display",
                        subtitle = "Render video or active slide cleanly on USB-C HDMI / DisplayPort displays while keeping controls and sidebars on phone.",
                        checked = settings.autoUseExternalDisplay,
                        onCheckedChange = onToggleAutoExternalDisplay,
                        testTag = "setting_external_display_switch"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = "Custom Cast Receiver Application ID",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Leave blank to use Google's Default Media Receiver, or enter your registered Cast Receiver App ID (restart app to apply).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = receiverIdInput,
                            onValueChange = { receiverIdInput = it },
                            placeholder = { Text("e.g. A1B2C3D4 (optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = {
                            onSaveCastReceiverId(receiverIdInput)
                            scope.launch {
                                snackbarHostState.showSnackbar("Cast Receiver App ID saved.")
                            }
                        }) {
                            Text("Save")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Text("Supported TV & Storage Modes", style = MaterialTheme.typography.titleSmall, color = ElectricCyan)
                    Text(
                        text = "• Shared & SD Storage: Automatically discovered via MediaStore.\n" +
                            "• USB Storage (OTG): Browse MKV/MP4 & PPTX/PPT/ODP folders via Android Storage Access Framework.\n" +
                            "• USB-C HDMI / DisplayPort: Dedicated Android Presentation outputs video or current slide to TV with NO sidebar, while phone keeps chapters/thumbnails/notes.\n" +
                            "• Google Cast: Streams video or active slides over LAN to Cast receiver; TV displays only media/slide while phone stays sole remote.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                SettingsSectionCard(title = "Privacy & History") {
                    OutlinedButton(
                        onClick = {
                            onClearHistory()
                            scope.launch {
                                snackbarHostState.showSnackbar("Playback and presentation history cleared.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Playback & Presentation History", color = CinemaAmber)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = ElectricCyan
            )
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
