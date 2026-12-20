package com.musicbee.mobile.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicbee.mobile.data.model.OpenServerState
import com.musicbee.mobile.data.model.OpenServerType
import com.musicbee.mobile.data.model.PodcastEpisode
import com.musicbee.mobile.data.model.PodcastFeed
import com.musicbee.mobile.data.model.SpotifyState
import com.musicbee.mobile.data.model.SpotifyTrackItem
import com.musicbee.mobile.data.model.Track
import com.musicbee.mobile.online.model.OnlineMusicUiState
import com.musicbee.mobile.online.model.UnifiedTrack
import com.musicbee.mobile.online.ui.OnlineAudiusTab
import com.musicbee.mobile.online.ui.OnlineOpenverseTab
import com.musicbee.mobile.online.ui.OnlineRadioBrowserTab
import com.musicbee.mobile.ui.components.AlbumArtworkBox
import com.musicbee.mobile.ui.components.AudioQualityBadge
import com.musicbee.mobile.ui.components.formatDuration
import com.musicbee.mobile.ui.theme.StatusConnected
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamingScreen(
    onlineState: OnlineMusicUiState,
    openServerState: OpenServerState,
    podcastFeeds: List<PodcastFeed>,
    podcastEpisodes: List<PodcastEpisode>,
    isLoadingPodcasts: Boolean,
    spotifyState: SpotifyState,
    onEnsureOnlineLoaded: () -> Unit,
    onOnlineSearchChanged: (String, Int) -> Unit,
    onSelectOpenverseCategory: (String) -> Unit,
    onSelectAudiusGenre: (String) -> Unit,
    onSelectRadioFilter: (String) -> Unit,
    onPlayUnifiedTrack: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
    onAddUnifiedToQueue: (UnifiedTrack) -> Unit,
    onToggleOnlineFavorite: (UnifiedTrack) -> Unit,
    onSaveAudiusApiKey: (String) -> Unit,
    onDismissOnlinePrivacy: () -> Unit,
    onInspectLicense: (UnifiedTrack) -> Unit,
    onConnectOpenServer: (OpenServerType, String, String, String) -> Unit,
    onDisconnectOpenServer: () -> Unit,
    onPlayServerTrack: (Track, List<Track>) -> Unit,
    onLoadPodcastFeed: (String) -> Unit,
    onPlayPodcastEpisode: (PodcastEpisode) -> Unit,
    onStartSpotifyAuth: (String) -> Unit,
    onRefreshSpotify: () -> Unit,
    onPlaySpotifyTrack: (SpotifyTrackItem) -> Unit,
    onDisconnectSpotify: () -> Unit
) {
    val tabs = listOf("Live Radio", "Free CC Music", "Audius", "Podcasts", "Subsonic / Jellyfin", "Spotify")
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        onEnsureOnlineLoaded()
    }

    BackHandler(enabled = pagerState.currentPage != 0) {
        coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Online & Streaming") },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        ScrollableTabRow(
            selectedTabIndex = pagerState.currentPage,
            containerColor = MaterialTheme.colorScheme.background,
            edgePadding = 12.dp
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = pagerState.currentPage == idx,
                    onClick = {
                        coroutineScope.launch { pagerState.animateScrollToPage(idx) }
                    },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 0,
            modifier = Modifier.fillMaxSize()
        ) { tab ->
            when (tab) {
                0 -> OnlineRadioBrowserTab(
                    state = onlineState,
                    onSearchChanged = { onOnlineSearchChanged(it, 0) },
                    onSelectFilter = onSelectRadioFilter,
                    onPlayStation = onPlayUnifiedTrack,
                    onToggleFavorite = onToggleOnlineFavorite,
                    onDismissPrivacyNotice = onDismissOnlinePrivacy,
                    onRetry = { onSelectRadioFilter(onlineState.selectedRadioFilter) },
                    onInspectLicense = onInspectLicense
                )
                1 -> OnlineOpenverseTab(
                    state = onlineState,
                    onSearchChanged = { onOnlineSearchChanged(it, 1) },
                    onSelectCategory = onSelectOpenverseCategory,
                    onPlayTrack = onPlayUnifiedTrack,
                    onAddToQueue = onAddUnifiedToQueue,
                    onToggleFavorite = onToggleOnlineFavorite,
                    onDismissPrivacyNotice = onDismissOnlinePrivacy,
                    onRetry = { onSelectOpenverseCategory(onlineState.selectedOpenverseCategory) },
                    onInspectLicense = onInspectLicense
                )
                2 -> OnlineAudiusTab(
                    state = onlineState,
                    onSearchChanged = { onOnlineSearchChanged(it, 2) },
                    onSelectGenre = onSelectAudiusGenre,
                    onPlayTrack = onPlayUnifiedTrack,
                    onAddToQueue = onAddUnifiedToQueue,
                    onToggleFavorite = onToggleOnlineFavorite,
                    onSaveApiKey = onSaveAudiusApiKey,
                    onDismissPrivacyNotice = onDismissOnlinePrivacy,
                    onRetry = { onSelectAudiusGenre(onlineState.selectedAudiusGenre) },
                    onInspectLicense = onInspectLicense
                )
                3 -> PodcastsTab(
                    feeds = podcastFeeds,
                    episodes = podcastEpisodes,
                    isLoading = isLoadingPodcasts,
                    onLoadFeed = onLoadPodcastFeed,
                    onPlayEpisode = onPlayPodcastEpisode
                )
                4 -> OpenServerTab(
                    state = openServerState,
                    onConnect = onConnectOpenServer,
                    onDisconnect = onDisconnectOpenServer,
                    onPlayTrack = onPlayServerTrack
                )
                5 -> SpotifyTab(
                    state = spotifyState,
                    onStartAuth = onStartSpotifyAuth,
                    onRefresh = onRefreshSpotify,
                    onPlayTrack = onPlaySpotifyTrack,
                    onDisconnect = onDisconnectSpotify
                )
            }
        }
    }
}

@Composable
private fun PodcastsTab(
    feeds: List<PodcastFeed>,
    episodes: List<PodcastEpisode>,
    isLoading: Boolean,
    onLoadFeed: (String) -> Unit,
    onPlayEpisode: (PodcastEpisode) -> Unit
) {
    var feedUrlInput by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = feedUrlInput,
                    onValueChange = { feedUrlInput = it },
                    placeholder = { Text("Paste Podcast RSS feed URL...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (feedUrlInput.isNotBlank()) {
                            onLoadFeed(feedUrlInput)
                            feedUrlInput = ""
                        }
                    }
                ) {
                    Text("Load")
                }
            }
        }

        item {
            Text(
                text = "Subscribed & Featured Feeds",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        items(feeds, key = { it.url }) { feed ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onLoadFeed(feed.url) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(Icons.Default.Podcasts, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(feed.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (feed.author.isNotBlank()) {
                            Text(feed.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text("Episodes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (isLoading) {
            item {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp))
                }
            }
        }

        if (episodes.isNotEmpty()) {
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Episodes (${episodes.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(episodes, key = { it.id }) { ep ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayEpisode(ep) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        AlbumArtworkBox(artworkUri = ep.artworkUrl, accentColorHex = 0xFF3A2908L, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ep.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${ep.feedTitle} • ${formatDuration(ep.durationMs)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play episode", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenServerTab(
    state: OpenServerState,
    onConnect: (OpenServerType, String, String, String) -> Unit,
    onDisconnect: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit
) {
    var selectedType by remember(state.serverType) { mutableStateOf(state.serverType) }
    var serverUrl by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    var username by remember(state.username) { mutableStateOf(state.username) }
    var password by remember { mutableStateOf("") }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.CloudQueue,
                            contentDescription = null,
                            tint = if (state.isConnected) StatusConnected else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.isConnected) StatusConnected else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OpenServerType.entries.forEach { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { selectedType = type },
                                label = { Text(type.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("Server URL (e.g. https://music.example.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onConnect(selectedType, serverUrl, username, password) },
                            enabled = !state.isLoading && serverUrl.isNotBlank() && username.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.isLoading) "Connecting..." else "Connect & Load")
                        }
                        if (state.isConnected) {
                            OutlinedButton(onClick = onDisconnect) {
                                Text("Disconnect")
                            }
                        }
                    }
                }
            }
        }

        items(state.tracks, key = { it.id }) { track ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlayTrack(track, state.tracks) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp)
                ) {
                    AlbumArtworkBox(artworkUri = track.artworkUri, accentColorHex = track.artworkColorHex, size = 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AudioQualityBadge(format = track.format, isLossless = track.isLossless)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${track.artist} • ${track.album}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(formatDuration(track.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun SpotifyTab(
    state: SpotifyState,
    onStartAuth: (String) -> Unit,
    onRefresh: () -> Unit,
    onPlayTrack: (SpotifyTrackItem) -> Unit,
    onDisconnect: () -> Unit
) {
    var clientIdInput by remember(state.clientId) { mutableStateOf(state.clientId) }
    var spotifySearchQuery by remember { mutableStateOf("") }
    BackHandler(enabled = spotifySearchQuery.isNotBlank()) { spotifySearchQuery = "" }

    val filteredTracks = remember(state.tracks, spotifySearchQuery) {
        val q = spotifySearchQuery.trim().lowercase()
        if (q.isBlank()) {
            state.tracks
        } else {
            state.tracks.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp)
                ) {
                    Text(
                        text = "Spotify Connect (Premium Required)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isConnected) StatusConnected else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!state.isConnected) {
                        Text(
                            text = "1. Create a free app at developer.spotify.com/dashboard\n2. Add Redirect URI: musicbeemobile://spotify-callback\n3. Paste your Client ID below and tap Connect.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = clientIdInput,
                            onValueChange = { clientIdInput = it },
                            label = { Text("Spotify Client ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onStartAuth(clientIdInput) },
                            enabled = clientIdInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Connect Spotify Account")
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Refresh Liked Songs")
                            }
                            OutlinedButton(onClick = onDisconnect) {
                                Text("Disconnect")
                            }
                        }
                    }
                }
            }
        }

        if (state.isConnected && state.tracks.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = spotifySearchQuery,
                    onValueChange = { spotifySearchQuery = it },
                    placeholder = { Text("Filter ${state.tracks.size} Liked Songs...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (spotifySearchQuery.isNotBlank()) {
                            IconButton(onClick = { spotifySearchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (state.isLoading) {
            item {
                Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp))
                }
            }
        }

        items(filteredTracks, key = { it.uri }) { item ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlayTrack(item) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp)
                ) {
                    AlbumArtworkBox(artworkUri = item.artworkUrl, accentColorHex = 0xFF1DB954L, size = 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = "${item.artist} • ${item.album}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onPlayTrack(item) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play on Spotify", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
