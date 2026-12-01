package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.ExcludedFolder
import com.example.model.MediaPermissionStatus
import com.example.model.PresentationItem
import com.example.model.SortDirection
import com.example.model.VideoFolder
import com.example.model.VideoItem
import com.example.model.VideoSortOption
import com.example.ui.components.CastActionButton
import com.example.ui.components.ContinueReadingCard
import com.example.ui.components.ContinueWatchingCard
import com.example.ui.components.EmptyLibraryHero
import com.example.ui.components.EmptyPresentationsHero
import com.example.ui.components.MediaPermissionBanner
import com.example.ui.components.OpenedFolderHeader
import com.example.ui.components.PresentationLibraryRow
import com.example.ui.components.VideoFolderRow
import com.example.ui.components.VideoLibraryRow
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.ElectricCyan

private enum class LibraryTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    FOLDERS("Folders", Icons.Rounded.Folder, Icons.Outlined.Folder),
    ALL("All Videos", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
    PRESENTATIONS("Presentations", Icons.Rounded.Slideshow, Icons.Outlined.Slideshow),
    RECENT("Recent", Icons.Rounded.History, Icons.Rounded.History),
    FAVORITES("Favorites", Icons.Rounded.Favorite, Icons.Rounded.FavoriteBorder)
}

private enum class PresentationSubFilter(val label: String) {
    ALL("All"),
    RECENT("Recent"),
    FAVORITES("Favorites")
}

private val PRESENTATION_PICKER_MIMES = arrayOf(
    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
    "application/vnd.oasis.opendocument.presentation",
    "*/*"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoLibraryScreen(
    allVideos: List<VideoItem>,
    recentVideos: List<VideoItem>,
    favoriteVideos: List<VideoItem>,
    discoveredFolders: List<VideoFolder>,
    excludedFolders: List<ExcludedFolder>,
    sortOption: VideoSortOption,
    sortDirection: SortDirection,
    isScanning: Boolean,
    permissionStatus: MediaPermissionStatus,
    libraryNotice: String?,
    isCastSdkAvailable: Boolean,
    isCasting: Boolean,
    onDismissNotice: () -> Unit,
    onRequestMediaPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPickVideoUri: (Uri) -> Unit,
    onPickFolderUri: (Uri) -> Unit,
    onRefreshLibrary: () -> Unit,
    onExcludeFolder: (folderKey: String, displayName: String) -> Unit,
    onRestoreExcludedFolder: (folderKey: String) -> Unit,
    onRemoveSafFolder: (folderUri: String) -> Unit,
    onSelectSortOption: (VideoSortOption) -> Unit,
    onToggleSortDirection: () -> Unit,
    onPlayVideo: (VideoItem, List<VideoItem>) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onMarkFolderSeen: (String) -> Unit = {},
    allPresentations: List<PresentationItem> = emptyList(),
    recentPresentations: List<PresentationItem> = emptyList(),
    favoritePresentations: List<PresentationItem> = emptyList(),
    presentationSortOption: VideoSortOption = VideoSortOption.NAME,
    presentationSortDirection: SortDirection = SortDirection.ASCENDING,
    onSelectPresentationSortOption: (VideoSortOption) -> Unit = {},
    onTogglePresentationSortDirection: () -> Unit = {},
    onPickPresentationUri: (Uri) -> Unit = {},
    onOpenPresentation: (PresentationItem, List<PresentationItem>) -> Unit = { _, _ -> },
    onTogglePresentationFavorite: (String) -> Unit = {}
) {
    var selectedTab by rememberSaveable { mutableStateOf(LibraryTab.FOLDERS) }
    var presentationSubFilter by rememberSaveable { mutableStateOf(PresentationSubFilter.ALL) }
    var openedFolderKey by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSortMenu by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val foldersListState = rememberLazyListState()
    val openedFolderListState = rememberLazyListState()
    val allVideosListState = rememberLazyListState()
    val presentationsListState = rememberLazyListState()
    val recentListState = rememberLazyListState()
    val favoritesListState = rememberLazyListState()

    val currentOpenedFolder = remember(discoveredFolders, openedFolderKey) {
        openedFolderKey?.let { key -> discoveredFolders.firstOrNull { it.folderKey == key } }
    }

    LaunchedEffect(openedFolderKey, currentOpenedFolder) {
        if (openedFolderKey != null && currentOpenedFolder == null) {
            openedFolderKey = null
        }
    }

    BackHandler(enabled = selectedTab == LibraryTab.FOLDERS && currentOpenedFolder != null) {
        openedFolderKey = null
    }

    val activeListState = when (selectedTab) {
        LibraryTab.FOLDERS -> if (currentOpenedFolder != null) openedFolderListState else foldersListState
        LibraryTab.ALL -> allVideosListState
        LibraryTab.PRESENTATIONS -> presentationsListState
        LibraryTab.RECENT -> recentListState
        LibraryTab.FAVORITES -> favoritesListState
    }

    val openVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickVideoUri(uri)
    }

    val openPresentationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickPresentationUri(uri)
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) onPickFolderUri(treeUri)
    }

    LaunchedEffect(libraryNotice) {
        if (!libraryNotice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(libraryNotice)
            onDismissNotice()
        }
    }

    val videosByFolderKey = remember(allVideos) {
        allVideos.groupBy { it.folderKey.ifBlank { it.folderUri ?: it.folderName } }
    }
    val presentationsByFolderKey = remember(allPresentations) {
        allPresentations.groupBy { it.folderKey.ifBlank { it.folderUri ?: it.folderName } }
    }

    val filteredFolders = remember(
        discoveredFolders,
        videosByFolderKey,
        presentationsByFolderKey,
        searchQuery
    ) {
        if (searchQuery.isBlank()) {
            discoveredFolders
        } else {
            discoveredFolders.filter { folder ->
                folder.displayName.contains(searchQuery, ignoreCase = true) ||
                    folder.pathLabel.contains(searchQuery, ignoreCase = true) ||
                    videosByFolderKey[folder.folderKey].orEmpty().any {
                        it.title.contains(searchQuery, ignoreCase = true) ||
                            it.fileName.contains(searchQuery, ignoreCase = true)
                    } ||
                    presentationsByFolderKey[folder.folderKey].orEmpty().any {
                        it.title.contains(searchQuery, ignoreCase = true) ||
                            it.fileName.contains(searchQuery, ignoreCase = true)
                    }
            }
        }
    }

    val openedFolderVideos = remember(
        currentOpenedFolder,
        videosByFolderKey,
        searchQuery,
        sortOption,
        sortDirection
    ) {
        val folder = currentOpenedFolder ?: return@remember emptyList()
        val folderVideos = videosByFolderKey[folder.folderKey].orEmpty()
        val filtered = if (searchQuery.isBlank()) {
            folderVideos
        } else {
            folderVideos.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.fileName.contains(searchQuery, ignoreCase = true)
            }
        }
        sortVideos(filtered, sortOption, sortDirection)
    }

    val openedFolderPresentations = remember(
        currentOpenedFolder,
        presentationsByFolderKey,
        searchQuery,
        presentationSortOption,
        presentationSortDirection
    ) {
        val folder = currentOpenedFolder ?: return@remember emptyList()
        val folderDecks = presentationsByFolderKey[folder.folderKey].orEmpty()
        val filtered = if (searchQuery.isBlank()) {
            folderDecks
        } else {
            folderDecks.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.fileName.contains(searchQuery, ignoreCase = true)
            }
        }
        sortPresentations(filtered, presentationSortOption, presentationSortDirection)
    }

    val activeVideoList = remember(
        selectedTab,
        searchQuery,
        sortOption,
        sortDirection,
        allVideos,
        recentVideos,
        favoriteVideos
    ) {
        when (selectedTab) {
            LibraryTab.FOLDERS, LibraryTab.PRESENTATIONS -> emptyList()
            LibraryTab.ALL -> {
                val filtered = if (searchQuery.isBlank()) allVideos else {
                    allVideos.filter {
                        it.title.contains(searchQuery, ignoreCase = true) ||
                            it.fileName.contains(searchQuery, ignoreCase = true) ||
                            it.folderName.contains(searchQuery, ignoreCase = true)
                    }
                }
                sortVideos(filtered, sortOption, sortDirection)
            }
            LibraryTab.RECENT -> {
                if (searchQuery.isBlank()) recentVideos else {
                    recentVideos.filter {
                        it.title.contains(searchQuery, ignoreCase = true) ||
                            it.fileName.contains(searchQuery, ignoreCase = true) ||
                            it.folderName.contains(searchQuery, ignoreCase = true)
                    }
                }
            }
            LibraryTab.FAVORITES -> {
                val filtered = if (searchQuery.isBlank()) favoriteVideos else {
                    favoriteVideos.filter {
                        it.title.contains(searchQuery, ignoreCase = true) ||
                            it.fileName.contains(searchQuery, ignoreCase = true) ||
                            it.folderName.contains(searchQuery, ignoreCase = true)
                    }
                }
                sortVideos(filtered, sortOption, sortDirection)
            }
        }
    }

    val activePresentationList = remember(
        selectedTab,
        presentationSubFilter,
        searchQuery,
        presentationSortOption,
        presentationSortDirection,
        allPresentations,
        recentPresentations,
        favoritePresentations
    ) {
        val base = when (selectedTab) {
            LibraryTab.PRESENTATIONS -> when (presentationSubFilter) {
                PresentationSubFilter.ALL -> allPresentations
                PresentationSubFilter.RECENT -> recentPresentations
                PresentationSubFilter.FAVORITES -> favoritePresentations
            }
            LibraryTab.RECENT -> recentPresentations
            LibraryTab.FAVORITES -> favoritePresentations
            else -> emptyList()
        }
        val filtered = if (searchQuery.isBlank()) {
            base
        } else {
            base.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.fileName.contains(searchQuery, ignoreCase = true) ||
                    it.folderName.contains(searchQuery, ignoreCase = true)
            }
        }
        if (selectedTab == LibraryTab.RECENT ||
            (selectedTab == LibraryTab.PRESENTATIONS && presentationSubFilter == PresentationSubFilter.RECENT)
        ) {
            filtered
        } else {
            sortPresentations(filtered, presentationSortOption, presentationSortDirection)
        }
    }

    val isPresentationSortContext = selectedTab == LibraryTab.PRESENTATIONS
    val effectiveSortOption = if (isPresentationSortContext) presentationSortOption else sortOption
    val effectiveSortDirection = if (isPresentationSortContext) presentationSortDirection else sortDirection

    val hasAnyNewFolderItems = remember(discoveredFolders) {
        discoveredFolders.any { (it.newVideoCount + it.newPresentationCount) > 0 }
    }
    val hasPermission = permissionStatus == MediaPermissionStatus.GRANTED

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = CyanContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ListAlt,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall
                            )
                            val subtitle = when {
                                allVideos.isNotEmpty() && allPresentations.isNotEmpty() ->
                                    "${allVideos.size} videos • ${allPresentations.size} presentations"
                                allPresentations.isNotEmpty() ->
                                    "${allPresentations.size} presentation${if (allPresentations.size == 1) "" else "s"} • Cinema & Slides"
                                allVideos.isNotEmpty() ->
                                    "${allVideos.size} video${if (allVideos.size == 1) "" else "s"} • Chapter Cinema"
                                else ->
                                    "Video Chapters & PowerPoint Reader"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    CastActionButton(
                        isCastSdkAvailable = isCastSdkAvailable,
                        isCasting = isCasting,
                        onUnavailableClick = { }
                    )
                    IconButton(
                        onClick = onRefreshLibrary,
                        enabled = !isScanning,
                        modifier = Modifier.testTag("refresh_library_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Library"
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.cd_settings)
                        )
                    }
                }
            )
        },
        bottomBar = {
            LibraryBottomNavigationBar(
                selectedTab = selectedTab,
                hasNewFolders = hasAnyNewFolderItems,
                onSelectTab = { tab ->
                    if (tab == LibraryTab.FOLDERS && selectedTab == LibraryTab.FOLDERS) {
                        openedFolderKey = null
                    }
                    selectedTab = tab
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = activeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp)
                    .testTag("video_library_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isScanning) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_scanning_indicator"),
                            color = ElectricCyan
                        )
                    }
                }

                if (!hasPermission && permissionStatus != MediaPermissionStatus.UNKNOWN &&
                    selectedTab != LibraryTab.PRESENTATIONS
                ) {
                    item {
                        MediaPermissionBanner(
                            status = permissionStatus,
                            onRequestPermission = onRequestMediaPermission,
                            onOpenSettings = onOpenAppSettings
                        )
                    }
                }

                // Continue Watching Card (Folders root / All Videos)
                val latestVideo = recentVideos.firstOrNull()
                if (latestVideo != null &&
                    latestVideo.lastPositionMs > 2000L &&
                    searchQuery.isBlank() &&
                    (selectedTab == LibraryTab.ALL || (selectedTab == LibraryTab.FOLDERS && currentOpenedFolder == null))
                ) {
                    item {
                        ContinueWatchingCard(
                            video = latestVideo,
                            onResume = { onPlayVideo(latestVideo, allVideos) }
                        )
                    }
                }

                // Continue Reading Card (Presentations tab or Folders root)
                val latestPresentation = recentPresentations.firstOrNull()
                if (latestPresentation != null &&
                    searchQuery.isBlank() &&
                    (selectedTab == LibraryTab.PRESENTATIONS ||
                        (selectedTab == LibraryTab.FOLDERS && currentOpenedFolder == null))
                ) {
                    item {
                        ContinueReadingCard(
                            presentation = latestPresentation,
                            onResume = { onOpenPresentation(latestPresentation, allPresentations) }
                        )
                    }
                }

                // Search Bar + Sort & Manual Picker Controls
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    if (selectedTab == LibraryTab.PRESENTATIONS) {
                                        "Search presentations..."
                                    } else {
                                        "Search videos, presentations, or folders..."
                                    }
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_search_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showSortMenu = true }
                                        .testTag("sort_selector_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                                            contentDescription = "Sort items",
                                            tint = ElectricCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Sort: ${effectiveSortOption.label}",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(
                                            imageVector = if (effectiveSortDirection == SortDirection.ASCENDING) {
                                                Icons.Rounded.ArrowUpward
                                            } else {
                                                Icons.Rounded.ArrowDownward
                                            },
                                            contentDescription = effectiveSortDirection.label,
                                            tint = CinemaAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    val availableSortOptions = if (isPresentationSortContext) {
                                        listOf(VideoSortOption.NAME, VideoSortOption.DATE_ADDED, VideoSortOption.SIZE)
                                    } else {
                                        VideoSortOption.entries
                                    }
                                    availableSortOptions.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.label) },
                                            onClick = {
                                                if (isPresentationSortContext) {
                                                    onSelectPresentationSortOption(option)
                                                } else {
                                                    onSelectSortOption(option)
                                                }
                                                showSortMenu = false
                                            },
                                            modifier = Modifier.testTag("sort_option_${option.name.lowercase()}")
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (effectiveSortDirection == SortDirection.ASCENDING) {
                                                    "Order: Ascending (Tap to flip)"
                                                } else {
                                                    "Order: Descending (Tap to flip)"
                                                }
                                            )
                                        },
                                        onClick = {
                                            if (isPresentationSortContext) {
                                                onTogglePresentationSortDirection()
                                            } else {
                                                onToggleSortDirection()
                                            }
                                            showSortMenu = false
                                        },
                                        modifier = Modifier.testTag("sort_direction_toggle")
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (selectedTab == LibraryTab.PRESENTATIONS) {
                                    OutlinedButton(
                                        onClick = { openPresentationLauncher.launch(PRESENTATION_PICKER_MIMES) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(38.dp)
                                            .testTag("open_presentation_file_button")
                                    ) {
                                        Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Open Deck", style = MaterialTheme.typography.labelMedium)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { openVideoLauncher.launch(arrayOf("video/*")) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(38.dp)
                                            .testTag("open_video_file_button")
                                    ) {
                                        Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("File", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { openFolderLauncher.launch(null) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .height(38.dp)
                                        .testTag("add_video_folder_button")
                                ) {
                                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("USB/Dir", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        if (selectedTab == LibraryTab.PRESENTATIONS) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PresentationSubFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = presentationSubFilter == filter,
                                        onClick = { presentationSubFilter = filter },
                                        label = { Text(filter.label) },
                                        modifier = Modifier.testTag("pres_filter_${filter.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                }

                // Tab Content
                when (selectedTab) {
                    LibraryTab.FOLDERS -> {
                        val opened = currentOpenedFolder
                        if (opened != null) {
                            item(key = "opened_header_${opened.folderKey}") {
                                OpenedFolderHeader(
                                    folder = opened,
                                    onBack = { openedFolderKey = null }
                                )
                            }
                            if (openedFolderVideos.isEmpty() && openedFolderPresentations.isEmpty()) {
                                item {
                                    EmptyLibraryHero(
                                        hasPermission = hasPermission,
                                        isScanning = isScanning,
                                        filterLabel = opened.displayName,
                                        isAllFilter = false,
                                        onRequestPermission = onRequestMediaPermission,
                                        onRefreshLibrary = onRefreshLibrary,
                                        onOpenVideo = { openVideoLauncher.launch(arrayOf("video/*")) },
                                        onAddFolder = { openFolderLauncher.launch(null) }
                                    )
                                }
                            } else {
                                if (openedFolderVideos.isNotEmpty()) {
                                    item(key = "folder_videos_heading") {
                                        Text(
                                            text = "VIDEOS (${openedFolderVideos.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ElectricCyan,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                    items(openedFolderVideos, key = { "v_${it.uri}" }) { video ->
                                        VideoLibraryRow(
                                            video = video,
                                            onClick = { onPlayVideo(video, openedFolderVideos) },
                                            onToggleFavorite = { onToggleFavorite(video.uri) }
                                        )
                                    }
                                }
                                if (openedFolderPresentations.isNotEmpty()) {
                                    item(key = "folder_presentations_heading") {
                                        Text(
                                            text = "PRESENTATIONS (${openedFolderPresentations.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CinemaAmber,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                    items(openedFolderPresentations, key = { "p_${it.uri}" }) { pres ->
                                        PresentationLibraryRow(
                                            presentation = pres,
                                            onClick = { onOpenPresentation(pres, openedFolderPresentations) },
                                            onToggleFavorite = { onTogglePresentationFavorite(pres.uri) }
                                        )
                                    }
                                }
                            }
                        } else {
                            if (excludedFolders.isNotEmpty()) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${excludedFolders.size} excluded folder${if (excludedFolders.size == 1) "" else "s"}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = CinemaAmber
                                        )
                                        TextButton(onClick = {
                                            excludedFolders.forEach { onRestoreExcludedFolder(it.folderKey) }
                                        }) {
                                            Text("Restore All")
                                        }
                                    }
                                }
                            }

                            if (filteredFolders.isEmpty()) {
                                item {
                                    EmptyLibraryHero(
                                        hasPermission = hasPermission,
                                        isScanning = isScanning,
                                        filterLabel = selectedTab.label,
                                        isAllFilter = true,
                                        onRequestPermission = onRequestMediaPermission,
                                        onRefreshLibrary = onRefreshLibrary,
                                        onOpenVideo = { openVideoLauncher.launch(arrayOf("video/*")) },
                                        onAddFolder = { openFolderLauncher.launch(null) }
                                    )
                                }
                            } else {
                                items(filteredFolders, key = { "folder_${it.folderKey}" }) { folder ->
                                    VideoFolderRow(
                                        folder = folder,
                                        onClick = {
                                            openedFolderKey = folder.folderKey
                                            if (folder.newVideoCount > 0 || folder.newPresentationCount > 0) {
                                                onMarkFolderSeen(folder.folderKey)
                                            }
                                        },
                                        onExclude = {
                                            onExcludeFolder(folder.folderKey, folder.displayName)
                                        },
                                        onRemoveSaf = {
                                            onRemoveSafFolder(folder.folderKey)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    LibraryTab.ALL -> {
                        if (activeVideoList.isEmpty()) {
                            item {
                                EmptyLibraryHero(
                                    hasPermission = hasPermission,
                                    isScanning = isScanning,
                                    filterLabel = selectedTab.label,
                                    isAllFilter = true,
                                    onRequestPermission = onRequestMediaPermission,
                                    onRefreshLibrary = onRefreshLibrary,
                                    onOpenVideo = { openVideoLauncher.launch(arrayOf("video/*")) },
                                    onAddFolder = { openFolderLauncher.launch(null) }
                                )
                            }
                        } else {
                            items(activeVideoList, key = { "all_v_${it.uri}" }) { video ->
                                VideoLibraryRow(
                                    video = video,
                                    onClick = { onPlayVideo(video, activeVideoList) },
                                    onToggleFavorite = { onToggleFavorite(video.uri) }
                                )
                            }
                        }
                    }

                    LibraryTab.PRESENTATIONS -> {
                        if (activePresentationList.isEmpty()) {
                            item {
                                EmptyPresentationsHero(
                                    isScanning = isScanning,
                                    filterLabel = presentationSubFilter.label,
                                    onRefreshLibrary = onRefreshLibrary,
                                    onOpenDeck = { openPresentationLauncher.launch(PRESENTATION_PICKER_MIMES) },
                                    onAddFolder = { openFolderLauncher.launch(null) }
                                )
                            }
                        } else {
                            items(activePresentationList, key = { "pres_${it.uri}" }) { pres ->
                                PresentationLibraryRow(
                                    presentation = pres,
                                    onClick = { onOpenPresentation(pres, activePresentationList) },
                                    onToggleFavorite = { onTogglePresentationFavorite(pres.uri) }
                                )
                            }
                        }
                    }

                    LibraryTab.RECENT, LibraryTab.FAVORITES -> {
                        if (activeVideoList.isEmpty() && activePresentationList.isEmpty()) {
                            item {
                                EmptyLibraryHero(
                                    hasPermission = hasPermission,
                                    isScanning = isScanning,
                                    filterLabel = selectedTab.label,
                                    isAllFilter = false,
                                    onRequestPermission = onRequestMediaPermission,
                                    onRefreshLibrary = onRefreshLibrary,
                                    onOpenVideo = { openVideoLauncher.launch(arrayOf("video/*")) },
                                    onAddFolder = { openFolderLauncher.launch(null) }
                                )
                            }
                        } else {
                            if (activePresentationList.isNotEmpty()) {
                                item(key = "${selectedTab.name}_pres_header") {
                                    Text(
                                        text = "PRESENTATIONS (${activePresentationList.size})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CinemaAmber,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                items(activePresentationList, key = { "tab_p_${it.uri}" }) { pres ->
                                    PresentationLibraryRow(
                                        presentation = pres,
                                        onClick = { onOpenPresentation(pres, activePresentationList) },
                                        onToggleFavorite = { onTogglePresentationFavorite(pres.uri) }
                                    )
                                }
                            }
                            if (activeVideoList.isNotEmpty()) {
                                item(key = "${selectedTab.name}_vid_header") {
                                    Text(
                                        text = "VIDEOS (${activeVideoList.size})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ElectricCyan,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                items(activeVideoList, key = { "tab_v_${it.uri}" }) { video ->
                                    VideoLibraryRow(
                                        video = video,
                                        onClick = { onPlayVideo(video, activeVideoList) },
                                        onToggleFavorite = { onToggleFavorite(video.uri) }
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun LibraryBottomNavigationBar(
    selectedTab: LibraryTab,
    hasNewFolders: Boolean,
    onSelectTab: (LibraryTab) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            thickness = 0.5.dp
        )
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets,
            modifier = Modifier.testTag("bottom_navigation_bar")
        ) {
            LibraryTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    alwaysShowLabel = true,
                    icon = {
                        val iconVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon
                        if (tab == LibraryTab.FOLDERS && hasNewFolders) {
                            BadgedBox(
                                badge = {
                                    Badge(
                                        containerColor = CinemaAmber,
                                        modifier = Modifier.size(8.dp)
                                    )
                                }
                            ) {
                                Icon(
                                    imageVector = iconVector,
                                    contentDescription = null
                                )
                            }
                        } else {
                            Icon(
                                imageVector = iconVector,
                                contentDescription = null
                            )
                        }
                    },
                    label = {
                        Text(
                            text = tab.label,
                            fontSize = 10.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ElectricCyan,
                        selectedTextColor = ElectricCyan,
                        indicatorColor = CyanContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("filter_tab_${tab.name.lowercase()}")
                )
            }
        }
    }
}

fun sortVideos(
    videos: List<VideoItem>,
    option: VideoSortOption,
    direction: SortDirection
): List<VideoItem> {
    val baseComparator: Comparator<VideoItem> = when (option) {
        VideoSortOption.NAME -> compareBy<VideoItem> { it.title.lowercase() }.thenBy { it.fileName.lowercase() }
        VideoSortOption.DATE_ADDED -> compareBy<VideoItem> { it.dateAddedMs }.thenBy { it.title.lowercase() }
        VideoSortOption.DURATION -> compareBy<VideoItem> { it.durationMs }.thenBy { it.title.lowercase() }
        VideoSortOption.SIZE -> compareBy<VideoItem> { it.sizeBytes }.thenBy { it.title.lowercase() }
    }
    return if (direction == SortDirection.ASCENDING) {
        videos.sortedWith(baseComparator)
    } else {
        videos.sortedWith(baseComparator.reversed())
    }
}

fun sortPresentations(
    presentations: List<PresentationItem>,
    option: VideoSortOption,
    direction: SortDirection
): List<PresentationItem> {
    val baseComparator: Comparator<PresentationItem> = when (option) {
        VideoSortOption.NAME, VideoSortOption.DURATION ->
            compareBy<PresentationItem> { it.title.lowercase() }.thenBy { it.fileName.lowercase() }
        VideoSortOption.DATE_ADDED ->
            compareBy<PresentationItem> { it.lastModifiedMs }.thenBy { it.title.lowercase() }
        VideoSortOption.SIZE ->
            compareBy<PresentationItem> { it.sizeBytes }.thenBy { it.title.lowercase() }
    }
    return if (direction == SortDirection.ASCENDING) {
        presentations.sortedWith(baseComparator)
    } else {
        presentations.sortedWith(baseComparator.reversed())
    }
}
