package com.musicbee.mobile.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicbee.mobile.data.model.Track
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.ui.LicenseAttributionDialog
import com.musicbee.mobile.ui.components.MiniPlayerBar
import com.musicbee.mobile.ui.screens.EqualizerScreen
import com.musicbee.mobile.ui.screens.LibraryScreen
import com.musicbee.mobile.ui.screens.NowPlayingScreen
import com.musicbee.mobile.ui.screens.PlaylistsScreen
import com.musicbee.mobile.ui.screens.SettingsScreen
import com.musicbee.mobile.ui.screens.StreamingScreen
import com.musicbee.mobile.ui.screens.TagEditorDialog
import com.musicbee.mobile.ui.theme.MusicBeeTheme
import com.musicbee.mobile.viewmodel.MusicBeeViewModel

private data class NavTab(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicBeeApp(
    viewModel: MusicBeeViewModel,
    onRequestAudioPermission: () -> Unit,
    onStartSpotifyAuth: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val onlineState by viewModel.onlineState.collectAsState()
    val isBuffering by viewModel.isBuffering.collectAsState()
    val playbackNotice by viewModel.playbackNotice.collectAsState()
    val openServerState by viewModel.openServerState.collectAsState()
    val podcastFeeds by viewModel.podcastFeeds.collectAsState()
    val podcastEpisodes by viewModel.podcastEpisodes.collectAsState()
    val isLoadingPodcasts by viewModel.isLoadingPodcasts.collectAsState()
    val spotifyState by viewModel.spotifyState.collectAsState()

    val tabs = remember {
        listOf(
            NavTab("Library", Icons.Default.LibraryMusic),
            NavTab("Playlists", Icons.AutoMirrored.Filled.QueueMusic),
            NavTab("Stream", Icons.Default.CloudQueue),
            NavTab("Equalizer", Icons.Default.Equalizer),
            NavTab("Settings", Icons.Default.Settings)
        )
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabBackStack = remember { mutableStateListOf<Int>() }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showEqualizerOverlay by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var editingTrack by remember { mutableStateOf<Track?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<Track?>(null) }
    var licenseDialogData by remember { mutableStateOf<Triple<String, String, LicenseInfo>?>(null) }
    val haptics = LocalHapticFeedback.current

    fun navigateToTab(newTab: Int) {
        if (selectedTab != newTab) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            tabBackStack.add(selectedTab)
            selectedTab = newTab
        }
    }

    // Hierarchical BackHandler: tab history / return to Library before ever exiting the app.
    // Note: Child BackHandlers (LibraryScreen / StreamingScreen / overlays below) are registered
    // later in composition so they intercept Back first before bubbling up to this handler.
    BackHandler(enabled = tabBackStack.isNotEmpty() || selectedTab != 0) {
        if (tabBackStack.isNotEmpty()) {
            selectedTab = tabBackStack.removeAt(tabBackStack.lastIndex)
        } else {
            selectedTab = 0
        }
    }

    MusicBeeTheme(skin = uiState.skin) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                bottomBar = {
                    Column {
                        MiniPlayerBar(
                            track = uiState.currentTrack,
                            radioStation = uiState.activeRadioStation,
                            isPlaying = uiState.isPlaying,
                            playbackProgressFlow = viewModel.playbackProgress,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNext = viewModel::nextTrack,
                            onClick = { showNowPlaying = true }
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            tabs.forEachIndexed { index, tab ->
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { navigateToTab(index) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { if (forward) it / 10 else -it / 10 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally(tween(200)) { if (forward) -it / 10 else it / 10 })
                    },
                    label = "mainBottomTab",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        0 -> LibraryScreen(
                            state = uiState,
                            onSearchChanged = viewModel::setSearchQuery,
                            onSortChanged = viewModel::setSortOption,
                            onPlayTrack = viewModel::playTrack,
                            onAddToQueue = viewModel::addToQueue,
                            onAddToPlaylist = { playlistPickerTrack = it },
                            onEditTags = { editingTrack = it },
                            onPlayRadio = viewModel::playRadioStation,
                            onOpenEqualizer = { navigateToTab(3) },
                            onRequestAudioPermission = onRequestAudioPermission,
                            onRescanLibrary = viewModel::scanLibrary
                        )
                        1 -> PlaylistsScreen(
                            state = uiState,
                            onPlayTracks = { list ->
                                if (list.isNotEmpty()) {
                                    viewModel.playTrack(list.first(), list)
                                }
                            },
                            onCreatePlaylist = { name, desc -> viewModel.createPlaylist(name, desc) },
                            onDeletePlaylist = viewModel::deletePlaylist
                        )
                        2 -> StreamingScreen(
                            onlineState = onlineState,
                            openServerState = openServerState,
                            podcastFeeds = podcastFeeds,
                            podcastEpisodes = podcastEpisodes,
                            isLoadingPodcasts = isLoadingPodcasts,
                            spotifyState = spotifyState,
                            onEnsureOnlineLoaded = viewModel::ensureOnlineCatalogLoaded,
                            onOnlineSearchChanged = viewModel::onOnlineSearchQueryChanged,
                            onSelectOpenverseCategory = viewModel::loadOpenverseCategory,
                            onSelectAudiusGenre = viewModel::loadAudiusGenre,
                            onSelectRadioFilter = viewModel::loadRadioBrowserFilter,
                            onPlayUnifiedTrack = viewModel::playUnifiedTrack,
                            onAddUnifiedToQueue = viewModel::addUnifiedTrackToQueue,
                            onToggleOnlineFavorite = viewModel::toggleOnlineFavorite,
                            onSaveAudiusApiKey = viewModel::saveCustomAudiusApiKey,
                            onDismissOnlinePrivacy = viewModel::dismissOnlinePrivacyNotice,
                            onInspectLicense = { ut ->
                                licenseDialogData = Triple(ut.title, ut.artist, ut.license)
                            },
                            onConnectOpenServer = viewModel::connectOpenServer,
                            onDisconnectOpenServer = viewModel::disconnectOpenServer,
                            onPlayServerTrack = viewModel::playTrack,
                            onLoadPodcastFeed = viewModel::loadPodcastFeed,
                            onPlayPodcastEpisode = viewModel::playPodcastEpisode,
                            onStartSpotifyAuth = onStartSpotifyAuth,
                            onRefreshSpotify = viewModel::refreshSpotifyTracks,
                            onPlaySpotifyTrack = viewModel::playSpotifyTrack,
                            onDisconnectSpotify = viewModel::disconnectSpotify
                        )
                        3 -> EqualizerScreen(
                            eqState = uiState.equalizer,
                            onBack = null,
                            onToggleEnabled = viewModel::toggleEqualizer,
                            onSelectPreset = viewModel::selectEqPreset,
                            onBandChanged = viewModel::setEqBand,
                            onPreampChanged = viewModel::setPreamp,
                            onBassBoostChanged = viewModel::setBassBoost,
                            onVirtualizerChanged = viewModel::setVirtualizer,
                            onReplayGainChanged = viewModel::setReplayGainMode,
                            onGaplessChanged = viewModel::setGapless,
                            onCrossfadeChanged = viewModel::setCrossfadeSeconds
                        )
                        4 -> SettingsScreen(
                            state = uiState,
                            onSkinSelected = viewModel::setSkin,
                            onOpenEqualizer = { navigateToTab(3) },
                            onRequestAudioPermission = onRequestAudioPermission
                        )
                    }
                }
            }

            // Full-screen Now Playing Overlay with smooth slide-up / fade transition
            AnimatedVisibility(
                visible = showNowPlaying,
                enter = slideInVertically(tween(280)) { it / 2 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(240)) { it / 2 } + fadeOut(tween(180))
            ) {
                BackHandler(enabled = showNowPlaying && !showEqualizerOverlay && !showQueueSheet && editingTrack == null && licenseDialogData == null) {
                    showNowPlaying = false
                }
                val currentLicense = viewModel.getLicenseForTrack(uiState.currentTrack)
                val playbackProgress by viewModel.playbackProgress.collectAsState()
                NowPlayingScreen(
                    state = uiState,
                    playbackProgress = playbackProgress,
                    isBuffering = isBuffering,
                    playbackNotice = playbackNotice,
                    licenseInfo = currentLicense,
                    onDismissNotice = viewModel::clearPlaybackNotice,
                    onShowLicense = {
                        val t = uiState.currentTrack
                        if (t != null && currentLicense != null) {
                            licenseDialogData = Triple(t.title, t.artist, currentLicense)
                        }
                    },
                    onDismiss = { showNowPlaying = false },
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onNext = viewModel::nextTrack,
                    onPrevious = viewModel::previousTrack,
                    onSeekTo = viewModel::seekTo,
                    onToggleShuffle = viewModel::toggleShuffle,
                    onCycleRepeat = viewModel::cycleRepeatMode,
                    onToggleAutoDj = viewModel::toggleAutoDj,
                    onRatingChanged = viewModel::setRating,
                    onToggleLove = viewModel::toggleLove,
                    onSpeedChanged = viewModel::setPlaybackSpeed,
                    onSleepTimerChanged = viewModel::setSleepTimer,
                    onOpenEqualizer = { showEqualizerOverlay = true },
                    onOpenQueue = { showQueueSheet = true },
                    onEditTags = { editingTrack = it }
                )
            }

            // Full-screen 10-Band Equalizer Overlay with smooth slide transition
            AnimatedVisibility(
                visible = showEqualizerOverlay,
                enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(220)) { it / 2 } + fadeOut(tween(160))
            ) {
                BackHandler(enabled = showEqualizerOverlay) {
                    showEqualizerOverlay = false
                }
                EqualizerScreen(
                    eqState = uiState.equalizer,
                    onBack = { showEqualizerOverlay = false },
                    onToggleEnabled = viewModel::toggleEqualizer,
                    onSelectPreset = viewModel::selectEqPreset,
                    onBandChanged = viewModel::setEqBand,
                    onPreampChanged = viewModel::setPreamp,
                    onBassBoostChanged = viewModel::setBassBoost,
                    onVirtualizerChanged = viewModel::setVirtualizer,
                    onReplayGainChanged = viewModel::setReplayGainMode,
                    onGaplessChanged = viewModel::setGapless,
                    onCrossfadeChanged = viewModel::setCrossfadeSeconds
                )
            }

            // Play Queue Bottom Sheet
            if (showQueueSheet) {
                ModalBottomSheet(onDismissRequest = { showQueueSheet = false }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Up Next Queue (${uiState.queue.size})",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(uiState.queue) { idx, track ->
                                val isPlayingItem = idx == uiState.currentQueueIndex
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.playTrack(track, uiState.queue)
                                        }
                                        .padding(vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "${idx + 1}.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isPlayingItem) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(26.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (isPlayingItem) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { viewModel.moveQueueItem(idx, idx - 1) },
                                        enabled = idx > 0
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move up")
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveQueueItem(idx, idx + 1) },
                                        enabled = idx < uiState.queue.lastIndex
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move down")
                                    }
                                    IconButton(onClick = { viewModel.removeFromQueue(idx) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove from queue")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Add-to-Playlist Picker Dialog
            playlistPickerTrack?.let { track ->
                var newPlaylistName by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { playlistPickerTrack = null },
                    title = { Text("Add to Playlist") },
                    text = {
                        Column {
                            Text(
                                text = "${track.title} — ${track.artist}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                            uiState.userPlaylists.forEach { playlist ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.addTrackToPlaylist(playlist, track.id)
                                            playlistPickerTrack = null
                                        }
                                        .padding(vertical = 10.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Text(playlist.name, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                            OutlinedTextField(
                                value = newPlaylistName,
                                onValueChange = { newPlaylistName = it },
                                label = { Text("Or create new playlist") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                if (newPlaylistName.isNotBlank()) {
                                    viewModel.createPlaylist(newPlaylistName, "", listOf(track.id))
                                }
                                playlistPickerTrack = null
                            },
                            enabled = newPlaylistName.isNotBlank()
                        ) {
                            Text("Create & Add")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { playlistPickerTrack = null }) {
                            Text("Close")
                        }
                    }
                )
            }

            // Tag & Lyrics Editor Dialog
            editingTrack?.let { track ->
                TagEditorDialog(
                    track = track,
                    onDismiss = { editingTrack = null },
                    onSave = { title, artist, album, genre, year, lyrics ->
                        viewModel.saveTrackTags(track, title, artist, album, genre, year, lyrics)
                    }
                )
            }

            // Track License & Attribution Dialog (required for Audius / Radio Browser compliance)
            licenseDialogData?.let { (title, artist, license) ->
                LicenseAttributionDialog(
                    title = title,
                    artist = artist,
                    license = license,
                    onDismiss = { licenseDialogData = null }
                )
            }
        }
    }
}
