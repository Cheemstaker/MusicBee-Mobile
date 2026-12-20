package com.musicbee.mobile.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.musicbee.mobile.data.local.AudioTagHelper
import com.musicbee.mobile.data.model.RepeatMode
import com.musicbee.mobile.data.model.Track
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.ui.components.AlbumArtworkBox
import com.musicbee.mobile.ui.components.AudioQualityBadge
import com.musicbee.mobile.ui.components.StarRatingBar
import com.musicbee.mobile.ui.components.bounceClick
import com.musicbee.mobile.ui.components.formatDuration
import com.musicbee.mobile.ui.theme.LovedHeart
import com.musicbee.mobile.ui.theme.StatusError
import com.musicbee.mobile.viewmodel.MusicBeeUiState
import com.musicbee.mobile.viewmodel.PlaybackProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun NowPlayingScreen(
    state: MusicBeeUiState,
    playbackProgress: PlaybackProgress,
    isBuffering: Boolean,
    playbackNotice: String?,
    licenseInfo: LicenseInfo?,
    onDismissNotice: () -> Unit,
    onShowLicense: () -> Unit,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoDj: () -> Unit,
    onRatingChanged: (Track, Float) -> Unit,
    onToggleLove: (Track) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onSleepTimerChanged: (Int?) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
    onEditTags: (Track) -> Unit
) {
    val track = state.currentTrack
    val radio = state.activeRadioStation
    var showLyrics by remember { mutableStateOf(false) }

    BackHandler(enabled = showLyrics) {
        showLyrics = false
    }

    // Dynamic artwork-tinted background color extracted off the main thread via Palette
    val fallbackTint = Color(track?.artworkColorHex ?: 0xFF3A2908L)
    var artworkTint by remember(track?.id, track?.artworkUri) { mutableStateOf(fallbackTint) }
    LaunchedEffect(track?.artworkUri) {
        val uriStr = track?.artworkUri
        if (!uriStr.isNullOrBlank()) {
            val extracted = withContext(Dispatchers.Default) {
                val path = Uri.parse(uriStr).path
                if (path != null && File(path).exists()) {
                    try {
                        val bmp = BitmapFactory.decodeFile(path)
                        if (bmp != null) {
                            val palette = Palette.from(bmp).generate()
                            val swatch = palette.darkVibrantSwatch
                                ?: palette.vibrantSwatch
                                ?: palette.dominantSwatch
                            bmp.recycle()
                            swatch?.rgb?.let { Color(it) }
                        } else {
                            null
                        }
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
            }
            if (extracted != null) {
                artworkTint = extracted
            }
        }
    }

    val bgColor = MaterialTheme.colorScheme.background
    val lrcLines = remember(track?.lyrics) { AudioTagHelper.parseLrcLines(track?.lyrics.orEmpty()) }
    val activeLrcIdx = remember(lrcLines, playbackProgress.positionMs) {
        lrcLines.indexOfLast { it.timeMs <= playbackProgress.positionMs }
    }
    val lrcListState = rememberLazyListState()
    LaunchedEffect(activeLrcIdx, showLyrics) {
        if (showLyrics && activeLrcIdx >= 0) {
            lrcListState.animateScrollToItem((activeLrcIdx - 1).coerceAtLeast(0))
        }
    }

    Surface(
        color = bgColor,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(artworkTint.copy(alpha = 0.42f), bgColor, bgColor)
                    )
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close Now Playing")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (radio != null) "INTERNET RADIO" else "NOW PLAYING",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (track != null && radio == null) {
                        Text(
                            text = track.qualityLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onOpenEqualizer) {
                    Icon(Icons.Default.Equalizer, contentDescription = "Equalizer")
                }
            }

            Spacer(Modifier.height(10.dp))

            if (isBuffering) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                )
            }

            if (!playbackNotice.isNullOrBlank()) {
                Surface(
                    color = StatusError.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = playbackNotice,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusError,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissNotice) {
                            Text("OK")
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Artwork or Synchronized LRC Lyrics panel
            if (showLyrics && track != null && radio == null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(276.dp)
                ) {
                    if (lrcLines.isNotEmpty()) {
                        LazyColumn(
                            state = lrcListState,
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 18.dp)
                        ) {
                            itemsIndexed(lrcLines) { idx, line ->
                                val isActive = idx == activeLrcIdx
                                Text(
                                    text = line.text,
                                    style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Text(
                                text = track.lyrics.ifBlank { "No embedded or .lrc lyrics found.\nTap Tags to add plain or [mm:ss] synced lyrics." },
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else {
                AlbumArtworkBox(
                    artworkUri = track?.artworkUri,
                    accentColorHex = track?.artworkColorHex ?: 0xFF4A3110L,
                    size = 276.dp,
                    cornerRadius = 18.dp,
                    isRadio = radio != null
                )
            }

            Spacer(Modifier.height(20.dp))

            // Title, Artist, Love button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = radio?.name ?: track?.title ?: "No Track Selected",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = radio?.let { "${it.genre} • ${it.bitrate}" }
                            ?: "${track?.artist.orEmpty()} — ${track?.album.orEmpty()}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (track != null && radio == null) {
                    IconButton(onClick = { onToggleLove(track) }) {
                        Icon(
                            imageVector = if (track.isLoved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Love track (Last.fm)",
                            tint = if (track.isLoved) LovedHeart else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (track != null && radio == null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StarRatingBar(
                        rating = track.rating,
                        onRatingChanged = { onRatingChanged(track, it) }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AudioQualityBadge(format = track.format, isLossless = track.isLossless)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Plays: ${track.playCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Seek bar
                val dur = playbackProgress.durationMs.coerceAtLeast(1L)
                Slider(
                    value = (playbackProgress.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac -> onSeekTo((frac * dur).toLong()) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = formatDuration(playbackProgress.positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDuration(playbackProgress.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Primary Transport Controls with haptic & spring press feedback
            val haptics = LocalHapticFeedback.current
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleShuffle()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onPrevious()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(34.dp))
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .size(68.dp)
                        .bounceClick(pressedScale = 0.90f, haptic = true, onClick = onTogglePlayPause)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = state.isPlaying,
                            transitionSpec = {
                                (fadeIn(tween(150)) + scaleIn(initialScale = 0.7f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.7f))
                            },
                            label = "nowPlayingPlayPause"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNext()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(34.dp))
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCycleRepeat()
                    }
                ) {
                    Icon(
                        imageVector = if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        contentDescription = "Repeat",
                        tint = if (state.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // MusicBee Quick Action Chips: AutoDJ, Lyrics, Speed, Sleep Timer, Queue, Tag Editor
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = state.autoDjEnabled,
                    onClick = onToggleAutoDj,
                    label = { Text("AutoDJ") },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = showLyrics,
                    onClick = { showLyrics = !showLyrics },
                    label = { Text("Lyrics") },
                    leadingIcon = { Icon(Icons.Default.Lyrics, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                AssistChip(
                    onClick = onOpenQueue,
                    label = { Text("Queue (${state.queue.size})") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f)
                AssistChip(
                    onClick = {
                        val nextIdx = (speeds.indexOf(state.playbackSpeed) + 1) % speeds.size
                        onSpeedChanged(speeds[nextIdx])
                    },
                    label = { Text("${state.playbackSpeed}x") },
                    leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                AssistChip(
                    onClick = {
                        val nextTimer = when (state.sleepTimerMinutes) {
                            null -> 15
                            15 -> 30
                            30 -> 60
                            else -> null
                        }
                        onSleepTimerChanged(nextTimer)
                    },
                    label = { Text(state.sleepTimerMinutes?.let { "Sleep ${it}m" } ?: "Sleep Off") },
                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                if (track != null && radio == null) {
                    AssistChip(
                        onClick = { onEditTags(track) },
                        label = { Text("Tags") },
                        leadingIcon = { Icon(Icons.Default.Tag, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }

            if (licenseInfo != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.Start,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AssistChip(
                        onClick = onShowLicense,
                        label = { Text("${licenseInfo.providerName} • License & Attribution") },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }
    }
}

@Composable
fun TagEditorDialog(
    track: Track,
    onDismiss: () -> Unit,
    onSave: (title: String, artist: String, album: String, genre: String, year: Int, lyrics: String) -> Unit
) {
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artist) }
    var album by remember { mutableStateOf(track.album) }
    var genre by remember { mutableStateOf(track.genre) }
    var yearText by remember { mutableStateOf(track.year.toString()) }
    var lyrics by remember { mutableStateOf(track.lyrics) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MusicBee Tag & Lyrics Editor") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(value = album, onValueChange = { album = it }, label = { Text("Album") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = genre,
                        onValueChange = { genre = it },
                        label = { Text("Genre") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = yearText,
                        onValueChange = { yearText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Year") },
                        singleLine = true,
                        modifier = Modifier.width(92.dp)
                    )
                }
                OutlinedTextField(
                    value = lyrics,
                    onValueChange = { lyrics = it },
                    label = { Text("Lyrics") },
                    minLines = 3,
                    maxLines = 5
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(title, artist, album, genre, yearText.toIntOrNull() ?: track.year, lyrics)
                    onDismiss()
                }
            ) {
                Text("Save Tags", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
