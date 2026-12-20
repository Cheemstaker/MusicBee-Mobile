package com.musicbee.mobile.online.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.OnlineMusicUiState
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import com.musicbee.mobile.ui.components.AlbumArtworkBox
import com.musicbee.mobile.ui.components.AudioQualityBadge
import com.musicbee.mobile.ui.components.bounceClick
import com.musicbee.mobile.ui.components.formatDuration
import com.musicbee.mobile.ui.theme.LovedHeart
import com.musicbee.mobile.ui.theme.StatusConnected
import com.musicbee.mobile.ui.theme.StatusError

@Composable
fun OnlineOpenverseTab(
    state: OnlineMusicUiState,
    onSearchChanged: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onPlayTrack: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
    onAddToQueue: (UnifiedTrack) -> Unit,
    onToggleFavorite: (UnifiedTrack) -> Unit,
    onDismissPrivacyNotice: () -> Unit,
    onRetry: () -> Unit,
    onInspectLicense: (UnifiedTrack) -> Unit
) {
    var showFavoritesOnly by remember { mutableStateOf(false) }
    BackHandler(enabled = showFavoritesOnly) { showFavoritesOnly = false }
    BackHandler(enabled = !showFavoritesOnly && state.openverseSearchQuery.isNotBlank()) { onSearchChanged("") }
    val favoriteKeys = remember(state.favoriteTracks) { state.favoriteTracks.map { it.stableKey }.toSet() }
    val displayList = if (showFavoritesOnly) {
        state.favoriteTracks.filter { it.source == TrackSource.OPENVERSE }
    } else {
        state.openverseTracks
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            AnimatedVisibility(visible = !state.privacyNoticeDismissed) {
                PrivacyDisclosureBanner(onDismiss = onDismissPrivacyNotice)
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = state.openverseSearchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = { Text("Search free CC & PD music (Openverse)...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.openverseSearchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload Openverse")
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = showFavoritesOnly,
                        onClick = { showFavoritesOnly = !showFavoritesOnly },
                        label = { Text("Saved (${state.favoriteTracks.count { it.source == TrackSource.OPENVERSE }})") },
                        leadingIcon = {
                            Icon(Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
                items(OnlineMusicUiState.OPENVERSE_CATEGORIES) { cat ->
                    FilterChip(
                        selected = !showFavoritesOnly && state.selectedOpenverseCategory == cat,
                        onClick = {
                            showFavoritesOnly = false
                            onSelectCategory(cat)
                        },
                        label = { Text(cat) }
                    )
                }
            }
        }

        item {
            Text(
                text = "Keyless Free CC Music • Openverse + Internet Archive (Jamendo, Wikimedia & Netlabels)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.openverseError != null) {
            item {
                ErrorBannerCard(
                    message = state.openverseError,
                    actionLabel = "Retry",
                    onAction = onRetry
                )
            }
        }

        if (state.isLoadingOpenverse) {
            item {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }

        if (!state.isLoadingOpenverse && displayList.isEmpty() && state.openverseError == null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showFavoritesOnly) "No saved Free CC tracks yet. Tap the heart on any track to save it."
                        else "No Free CC tracks matched \"${state.openverseSearchQuery}\" in ${state.selectedOpenverseCategory}. Try \"All\" or another keyword.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        items(displayList, key = { it.stableKey }) { track ->
            UnifiedTrackRow(
                track = track,
                isFavorite = track.stableKey in favoriteKeys,
                onPlay = { onPlayTrack(track, displayList) },
                onAddToQueue = { onAddToQueue(track) },
                onToggleFavorite = { onToggleFavorite(track) },
                onInspectLicense = { onInspectLicense(track) }
            )
        }
    }
}

@Composable
fun OnlineAudiusTab(
    state: OnlineMusicUiState,
    onSearchChanged: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onPlayTrack: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
    onAddToQueue: (UnifiedTrack) -> Unit,
    onToggleFavorite: (UnifiedTrack) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onDismissPrivacyNotice: () -> Unit,
    onRetry: () -> Unit,
    onInspectLicense: (UnifiedTrack) -> Unit
) {
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    BackHandler(enabled = showFavoritesOnly) { showFavoritesOnly = false }
    BackHandler(enabled = !showFavoritesOnly && state.audiusSearchQuery.isNotBlank()) { onSearchChanged("") }
    val favoriteKeys = remember(state.favoriteTracks) { state.favoriteTracks.map { it.stableKey }.toSet() }
    val displayList = if (showFavoritesOnly) {
        state.favoriteTracks.filter { it.source == TrackSource.AUDIUS }
    } else {
        state.audiusTracks
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            AnimatedVisibility(visible = !state.privacyNoticeDismissed) {
                PrivacyDisclosureBanner(onDismiss = onDismissPrivacyNotice)
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = state.audiusSearchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = { Text("Search Audius tracks & artists...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.audiusSearchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showApiKeyDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = "Audius API key",
                        tint = if (state.hasAudiusApiKey) StatusConnected else MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (state.recentSearches.isNotEmpty() && state.audiusSearchQuery.isBlank()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.recentSearches) { q ->
                        AssistChip(
                            onClick = { onSearchChanged(q) },
                            label = { Text(q) }
                        )
                    }
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = showFavoritesOnly,
                        onClick = { showFavoritesOnly = !showFavoritesOnly },
                        label = { Text("Favorites (${state.favoriteTracks.count { it.source == TrackSource.AUDIUS }})") },
                        leadingIcon = {
                            Icon(Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
                items(OnlineMusicUiState.AUDIUS_GENRES) { genre ->
                    FilterChip(
                        selected = !showFavoritesOnly && state.selectedAudiusGenre == genre,
                        onClick = {
                            showFavoritesOnly = false
                            onSelectGenre(genre)
                        },
                        label = { Text(genre) }
                    )
                }
            }
        }

        if (state.audiusError != null) {
            item {
                ErrorBannerCard(
                    message = state.audiusError,
                    actionLabel = if (!state.hasAudiusApiKey) "Add Free Key" else "Retry",
                    onAction = {
                        if (!state.hasAudiusApiKey) showApiKeyDialog = true else onRetry()
                    }
                )
            }
        }

        if (state.isLoadingAudius) {
            item {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }

        if (!state.isLoadingAudius && displayList.isEmpty() && state.audiusError == null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showFavoritesOnly) "No favorite Audius tracks yet. Tap the heart on any track to save it locally."
                        else "No Audius tracks found. Try another search or genre.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        items(displayList, key = { it.stableKey }) { track ->
            UnifiedTrackRow(
                track = track,
                isFavorite = track.stableKey in favoriteKeys,
                onPlay = { onPlayTrack(track, displayList) },
                onAddToQueue = { onAddToQueue(track) },
                onToggleFavorite = { onToggleFavorite(track) },
                onInspectLicense = { onInspectLicense(track) }
            )
        }
    }

    if (showApiKeyDialog) {
        var keyText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            title = { Text("Audius Free API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Audius offers a 100% free API key (500,000 req/month, no credit card) at docs.audius.org. You can also set AUDIUS_API_KEY in local.properties.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = keyText,
                        onValueChange = { keyText = it },
                        label = { Text("Paste Audius API Key (optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveApiKey(keyText)
                        showApiKeyDialog = false
                    }
                ) {
                    Text("Save & Reload")
                }
            },
            dismissButton = {
                TextButton(onClick = { showApiKeyDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
fun OnlineRadioBrowserTab(
    state: OnlineMusicUiState,
    onSearchChanged: (String) -> Unit,
    onSelectFilter: (String) -> Unit,
    onPlayStation: (UnifiedTrack, List<UnifiedTrack>) -> Unit,
    onToggleFavorite: (UnifiedTrack) -> Unit,
    onDismissPrivacyNotice: () -> Unit,
    onRetry: () -> Unit,
    onInspectLicense: (UnifiedTrack) -> Unit
) {
    var showFavoritesOnly by remember { mutableStateOf(false) }
    BackHandler(enabled = showFavoritesOnly) { showFavoritesOnly = false }
    BackHandler(enabled = !showFavoritesOnly && state.radioSearchQuery.isNotBlank()) { onSearchChanged("") }
    val favoriteKeys = remember(state.favoriteTracks) { state.favoriteTracks.map { it.stableKey }.toSet() }
    val displayList = if (showFavoritesOnly) {
        state.favoriteTracks.filter { it.source == TrackSource.RADIO_BROWSER }
    } else {
        state.radioStations
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            AnimatedVisibility(visible = !state.privacyNoticeDismissed) {
                PrivacyDisclosureBanner(onDismiss = onDismissPrivacyNotice)
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = state.radioSearchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = { Text("Search global & Indian live radio...") },
                    leadingIcon = { Icon(Icons.Default.Radio, contentDescription = null) },
                    trailingIcon = {
                        if (state.radioSearchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh stations")
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = showFavoritesOnly,
                        onClick = { showFavoritesOnly = !showFavoritesOnly },
                        label = { Text("Saved (${state.favoriteTracks.count { it.source == TrackSource.RADIO_BROWSER }})") },
                        leadingIcon = {
                            Icon(Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
                items(OnlineMusicUiState.RADIO_FILTERS) { filter ->
                    FilterChip(
                        selected = !showFavoritesOnly && state.selectedRadioFilter == filter,
                        onClick = {
                            showFavoritesOnly = false
                            onSelectFilter(filter)
                        },
                        label = { Text(filter) }
                    )
                }
            }
        }

        item {
            Text(
                text = "Keyless Radio Browser • Mirror: ${state.activeRadioMirror}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.radioError != null) {
            item {
                ErrorBannerCard(
                    message = state.radioError,
                    actionLabel = "Rotate Mirror",
                    onAction = onRetry
                )
            }
        }

        if (state.isLoadingRadio) {
            item {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        }

        if (!state.isLoadingRadio && displayList.isEmpty() && state.radioError == null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showFavoritesOnly) "No saved radio stations yet."
                        else "No live radio stations matched \"${state.radioSearchQuery}\" in ${state.selectedRadioFilter}. Try Global Top or another keyword.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        items(displayList, key = { it.stableKey }) { station ->
            UnifiedTrackRow(
                track = station,
                isFavorite = station.stableKey in favoriteKeys,
                onPlay = { onPlayStation(station, displayList) },
                onAddToQueue = null,
                onToggleFavorite = { onToggleFavorite(station) },
                onInspectLicense = { onInspectLicense(station) }
            )
        }
    }
}

@Composable
private fun PrivacyDisclosureBanner(onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(
                Icons.Default.PrivacyTip,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Online Music sends search & stream requests directly from your device to Audius / Radio Browser (zero backend, no tracking, streaming buffer only).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = StatusError.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = StatusError,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun UnifiedTrackRow(
    track: UnifiedTrack,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onAddToQueue: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onInspectLicense: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.985f, haptic = true, onClick = onPlay)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            AlbumArtworkBox(
                artworkUri = track.artworkUrl,
                accentColorHex = if (track.source == TrackSource.AUDIUS) 0xFF4B1D7FL else 0xFF164A5BL,
                size = 48.dp,
                isRadio = track.isLiveStream
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badgeText = if (track.bitrateKbps > 0) "${track.format} ${track.bitrateKbps}k" else track.format
                    AudioQualityBadge(format = badgeText, isLossless = false)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!track.isLiveStream && track.durationMs > 0L) {
                    Text(
                        text = "${track.license.providerName} • ${formatDuration(track.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (onAddToQueue != null) {
                IconButton(onClick = onAddToQueue, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Add to queue", modifier = Modifier.size(18.dp))
                }
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) LovedHeart else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onInspectLicense, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Info, contentDescription = "License & Attribution", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun LicenseAttributionDialog(
    title: String,
    artist: String,
    license: LicenseInfo,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Track License & Attribution") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Artist: $artist", style = MaterialTheme.typography.bodyMedium)
                Text("Provider: ${license.providerName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                Text("License: ${license.licenseType}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Offline Policy: Ephemeral streaming buffer only (no permanent downloads).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (license.attributionText.isNotBlank()) {
                    Text(
                        text = license.attributionText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (license.sourceUrl.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            try {
                                uriHandler.openUri(license.sourceUrl)
                            } catch (_: Exception) {
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Source Page")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
