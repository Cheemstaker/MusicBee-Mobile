package com.musicbee.mobile.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.gson.Gson
import com.musicbee.mobile.MusicBeeApplication
import com.musicbee.mobile.data.local.AudioTagHelper
import com.musicbee.mobile.data.local.MediaStoreScanner
import com.musicbee.mobile.data.local.PlaylistEntity
import com.musicbee.mobile.data.local.TrackMetadataEntity
import com.musicbee.mobile.data.model.AlbumSummary
import com.musicbee.mobile.data.model.AppSkin
import com.musicbee.mobile.data.model.ArtistSummary
import com.musicbee.mobile.data.model.EqualizerState
import com.musicbee.mobile.data.model.FolderSummary
import com.musicbee.mobile.data.model.GenreSummary
import com.musicbee.mobile.data.model.LibrarySortOption
import com.musicbee.mobile.data.model.OpenServerState
import com.musicbee.mobile.data.model.OpenServerType
import com.musicbee.mobile.data.model.Playlist
import com.musicbee.mobile.data.model.PodcastEpisode
import com.musicbee.mobile.data.model.PodcastFeed
import com.musicbee.mobile.data.model.RadioStation
import com.musicbee.mobile.data.model.RepeatMode
import com.musicbee.mobile.data.model.ReplayGainMode
import com.musicbee.mobile.data.model.SpotifyState
import com.musicbee.mobile.data.model.SpotifyTrackItem
import com.musicbee.mobile.data.model.Track
import com.musicbee.mobile.data.streaming.OpenStreamingClient
import com.musicbee.mobile.data.streaming.SpotifyClient
import com.musicbee.mobile.online.bridge.LocalAudioBridge
import com.musicbee.mobile.online.data.OnlineFavoriteEntity
import com.musicbee.mobile.online.data.OnlineMusicDatabase
import com.musicbee.mobile.online.data.RecentOnlineSearchEntity
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.OnlineMusicUiState
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import com.musicbee.mobile.online.provider.AudiusSourceProvider
import com.musicbee.mobile.online.provider.OpenverseSourceProvider
import com.musicbee.mobile.online.provider.RadioBrowserSourceProvider
import com.musicbee.mobile.player.MusicBeePlaybackService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

data class MusicBeeUiState(
    val skin: AppSkin = AppSkin.DARK_HONEY,
    val hasAudioPermission: Boolean = false,
    val isScanningLibrary: Boolean = false,
    val usingSampleLibrary: Boolean = true,
    val searchQuery: String = "",
    val sortOption: LibrarySortOption = LibrarySortOption.TITLE,
    val tracks: List<Track> = emptyList(),
    val radioStations: List<RadioStation> = MediaStoreScanner.defaultRadioStations(),
    val userPlaylists: List<Playlist> = emptyList(),
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentQueueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val autoDjEnabled: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerMinutes: Int? = null,
    val equalizer: EqualizerState = EqualizerState(),
    val activeRadioStation: RadioStation? = null
) {
    val filteredTracks: List<Track>
        get() {
            val q = searchQuery.trim().lowercase()
            val filtered = if (q.isEmpty()) {
                tracks
            } else {
                tracks.filter {
                    it.title.lowercase().contains(q) ||
                        it.artist.lowercase().contains(q) ||
                        it.album.lowercase().contains(q) ||
                        it.genre.lowercase().contains(q) ||
                        it.folderPath.lowercase().contains(q)
                }
            }
            return when (sortOption) {
                LibrarySortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
                LibrarySortOption.ARTIST -> filtered.sortedBy { it.artist.lowercase() }
                LibrarySortOption.ALBUM -> filtered.sortedBy { it.album.lowercase() }
                LibrarySortOption.YEAR -> filtered.sortedByDescending { it.year }
                LibrarySortOption.RATING -> filtered.sortedByDescending { it.rating }
                LibrarySortOption.RECENTLY_ADDED -> filtered.sortedByDescending { it.dateAddedSec }
            }
        }

    val albums: List<AlbumSummary>
        get() = filteredTracks.groupBy { it.album to it.artist }.map { (key, list) ->
            val first = list.first()
            AlbumSummary(
                name = key.first,
                artist = key.second,
                year = first.year,
                trackCount = list.size,
                artworkUri = list.firstNotNullOfOrNull { it.artworkUri },
                accentColorHex = first.artworkColorHex,
                tracks = list.sortedBy { it.trackNumber }
            )
        }.sortedBy { it.name.lowercase() }

    val artists: List<ArtistSummary>
        get() = filteredTracks.groupBy { it.artist }.map { (artist, list) ->
            ArtistSummary(
                name = artist,
                albumCount = list.map { it.album }.distinct().size,
                trackCount = list.size,
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }

    val genres: List<GenreSummary>
        get() = filteredTracks.groupBy { it.genre }.map { (genre, list) ->
            GenreSummary(
                name = genre,
                trackCount = list.size,
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }

    val folders: List<FolderSummary>
        get() = filteredTracks.groupBy { it.folderPath.ifBlank { "Device Music" } }.map { (path, list) ->
            val name = File(path).name.ifBlank { path }
            FolderSummary(
                name = name,
                path = path,
                trackCount = list.size,
                tracks = list
            )
        }.sortedBy { it.name.lowercase() }

    val smartPlaylists: List<Playlist>
        get() = listOf(
            Playlist(
                id = -1L,
                name = "Top Rated (4★+)",
                description = "Auto-playlist of your highest rated tracks",
                isSmart = true,
                trackIds = tracks.filter { it.rating >= 4.0f }.sortedByDescending { it.rating }.map { it.id }
            ),
            Playlist(
                id = -2L,
                name = "Loved Tracks",
                description = "Tracks marked with a heart",
                isSmart = true,
                trackIds = tracks.filter { it.isLoved }.map { it.id }
            ),
            Playlist(
                id = -3L,
                name = "Most Played",
                description = "Sorted by play count",
                isSmart = true,
                trackIds = tracks.sortedByDescending { it.playCount }.take(25).map { it.id }
            ),
            Playlist(
                id = -4L,
                name = "Lossless FLAC / WAV",
                description = "Audiophile lossless tracks in your library",
                isSmart = true,
                trackIds = tracks.filter { it.isLossless }.map { it.id }
            ),
            Playlist(
                id = -5L,
                name = "Recently Added",
                description = "Latest additions on your device",
                isSmart = true,
                trackIds = tracks.sortedByDescending { it.dateAddedSec }.take(25).map { it.id }
            )
        )
}

class MusicBeeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MusicBeeApplication
    private val dao = app.database.musicBeeDao()
    private val scanner = app.mediaScanner
    private val openStreamingClient = OpenStreamingClient(application)
    val spotifyClient = SpotifyClient(application)

    // Isolated Zero-Cost Online Music package (Openverse + Audius + Radio Browser + online_music.db)
    private val onlineDao = OnlineMusicDatabase.getInstance(application).onlineMusicDao()
    private val openverseProvider = OpenverseSourceProvider()
    private val audiusProvider = AudiusSourceProvider(application)
    private val radioBrowserProvider = RadioBrowserSourceProvider()
    private val onlineTrackRegistry = mutableMapOf<Long, UnifiedTrack>()
    private var onlineSearchDebounceJob: Job? = null
    private var openverseLoadJob: Job? = null
    private var audiusLoadJob: Job? = null
    private var radioLoadJob: Job? = null

    private val prefs = application.getSharedPreferences("musicbee_session_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var pendingPlayAction: (() -> Unit)? = null

    private val _uiState = MutableStateFlow(loadInitialUiState())
    val uiState: StateFlow<MusicBeeUiState> = _uiState.asStateFlow()

    private val _playbackProgress = MutableStateFlow(PlaybackProgress())
    val playbackProgress: StateFlow<PlaybackProgress> = _playbackProgress.asStateFlow()

    private val _onlineState = MutableStateFlow(
        OnlineMusicUiState(
            hasAudiusApiKey = audiusProvider.hasApiKey(),
            privacyNoticeDismissed = prefs.getBoolean("online_privacy_dismissed", false)
        )
    )
    val onlineState: StateFlow<OnlineMusicUiState> = _onlineState.asStateFlow()

    val isBuffering: StateFlow<Boolean> = MusicBeePlaybackService.isBuffering
    val playbackNotice: StateFlow<String?> = MusicBeePlaybackService.playbackNotice

    val openServerState: StateFlow<OpenServerState> = openStreamingClient.serverState
    val podcastFeeds: StateFlow<List<PodcastFeed>> = openStreamingClient.podcastFeeds
    val podcastEpisodes: StateFlow<List<PodcastEpisode>> = openStreamingClient.podcastEpisodes
    val isLoadingPodcasts: StateFlow<Boolean> = openStreamingClient.isLoadingPodcasts
    val spotifyState: StateFlow<SpotifyState> = spotifyClient.state

    private var rawTracks: List<Track> = MediaStoreScanner.sampleShowcaseTracks()
    private var metadataMap: Map<Long, TrackMetadataEntity> = emptyMap()

    init {
        connectToPlaybackService(application)
        observeDatabase()
        observeOnlineDatabase()
        scanLibrary()
        startPlaybackTicker()
    }

    private fun observeOnlineDatabase() {
        viewModelScope.launch {
            onlineDao.observeFavorites().collect { list ->
                val mapped = list.map { it.toUnifiedTrack() }
                mapped.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update { it.copy(favoriteTracks = mapped) }
            }
        }
        viewModelScope.launch {
            onlineDao.observeRecentSearches().collect { list ->
                _onlineState.update { it.copy(recentSearches = list.map { e -> e.query }) }
            }
        }
    }

    private fun loadInitialUiState(): MusicBeeUiState {
        val skinName = prefs.getString("skin", AppSkin.DARK_HONEY.name)
        val skin = AppSkin.entries.find { it.name == skinName } ?: AppSkin.DARK_HONEY
        val shuffle = prefs.getBoolean("shuffle", false)
        val repeatName = prefs.getString("repeat", RepeatMode.OFF.name)
        val repeat = RepeatMode.entries.find { it.name == repeatName } ?: RepeatMode.OFF
        val autoDj = prefs.getBoolean("auto_dj", false)
        val eqJson = prefs.getString("eq_state", null)
        val eq = if (eqJson != null) {
            try {
                gson.fromJson(eqJson, EqualizerState::class.java) ?: EqualizerState()
            } catch (_: Exception) {
                EqualizerState()
            }
        } else {
            EqualizerState()
        }
        return MusicBeeUiState(
            skin = skin,
            shuffleEnabled = shuffle,
            repeatMode = repeat,
            autoDjEnabled = autoDj,
            equalizer = eq
        )
    }

    private fun persistSessionState() {
        val s = _uiState.value
        prefs.edit()
            .putString("skin", s.skin.name)
            .putBoolean("shuffle", s.shuffleEnabled)
            .putString("repeat", s.repeatMode.name)
            .putBoolean("auto_dj", s.autoDjEnabled)
            .putLong("last_track_id", s.currentTrack?.id ?: -1L)
            .putLong("last_position_ms", _playbackProgress.value.positionMs)
            .putString("eq_state", gson.toJson(s.equalizer))
            .apply()
    }

    private fun connectToPlaybackService(application: Application) {
        val sessionToken = SessionToken(
            application,
            ComponentName(application, MusicBeePlaybackService::class.java)
        )
        val future = MediaController.Builder(application, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    applyPlayerModes(controller)
                    controller.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _uiState.update { it.copy(isPlaying = isPlaying) }
                            if (!isPlaying) persistSessionState()
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            val idx = controller.currentMediaItemIndex
                            val state = _uiState.value
                            if (state.activeRadioStation == null && idx in state.queue.indices) {
                                val nextTrack = state.queue[idx]
                                if (nextTrack.id != state.currentTrack?.id) {
                                    _playbackProgress.value = PlaybackProgress(0L, nextTrack.durationMs)
                                    _uiState.update {
                                        it.copy(
                                            currentTrack = nextTrack,
                                            currentQueueIndex = idx,
                                            durationMs = nextTrack.durationMs,
                                            positionMs = 0L
                                        )
                                    }
                                    incrementPlayCount(nextTrack)
                                    persistSessionState()
                                }
                            }
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) {
                                val state = _uiState.value
                                if (state.autoDjEnabled && state.tracks.isNotEmpty()) {
                                    val pick = state.tracks.random()
                                    val extended = state.queue + pick
                                    playTrack(pick, extended)
                                }
                            }
                        }
                    })
                    MusicBeePlaybackService.applyEqualizerState(_uiState.value.equalizer)
                    pendingPlayAction?.invoke()
                    pendingPlayAction = null
                } catch (_: Exception) {
                }
            },
            ContextCompat.getMainExecutor(application)
        )
    }

    private fun applyPlayerModes(controller: MediaController) {
        val s = _uiState.value
        controller.shuffleModeEnabled = s.shuffleEnabled
        controller.repeatMode = when (s.repeatMode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    private fun buildMediaItem(track: Track): MediaItem {
        val extras = Bundle().apply {
            track.replayGainTrackDb?.let { putFloat(MusicBeePlaybackService.EXTRA_RG_TRACK_DB, it) }
            track.replayGainAlbumDb?.let { putFloat(MusicBeePlaybackService.EXTRA_RG_ALBUM_DB, it) }
        }
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setDisplayTitle(track.title)
            .setSubtitle(track.artist)
            .setArtist(track.artist)
            .setAlbumArtist(track.albumArtist)
            .setAlbumTitle(track.album)
            .setDescription(track.album)
            .setGenre(track.genre)
            .setDurationMs(track.durationMs)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)

        if (!track.artworkUri.isNullOrBlank()) {
            metaBuilder.setArtworkUri(Uri.parse(track.artworkUri))
        }

        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.contentUri)
            .setMediaMetadata(metaBuilder.build())
            .build()
    }

    private fun observeDatabase() {
        viewModelScope.launch {
            dao.observeAllMetadata().collect { list ->
                metadataMap = list.associateBy { it.trackId }
                applyMetadataOverlay()
            }
        }
        viewModelScope.launch {
            dao.observePlaylists().collect { entities ->
                val playlists = entities.map { entity ->
                    val ids = entity.trackIdsCsv.split(",")
                        .mapNotNull { it.trim().toLongOrNull() }
                    Playlist(
                        id = entity.id,
                        name = entity.name,
                        description = entity.description,
                        isSmart = false,
                        trackIds = ids
                    )
                }
                _uiState.update { it.copy(userPlaylists = playlists) }
            }
        }
    }

    fun setAudioPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasAudioPermission = granted) }
        if (granted) {
            scanLibrary()
        }
    }

    fun scanLibrary() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningLibrary = true) }
            val scanned = scanner.scanDeviceAudio()
            val usingSamples = scanned.isEmpty()
            rawTracks = if (usingSamples) MediaStoreScanner.sampleShowcaseTracks() else scanned
            _uiState.update {
                it.copy(
                    isScanningLibrary = false,
                    usingSampleLibrary = usingSamples
                )
            }
            applyMetadataOverlay()

            val tracks = _uiState.value.tracks
            // Publish browseable tracks for Android Auto
            MusicBeePlaybackService.browseableTracks = tracks.take(150).map { buildMediaItem(it) }

            if (_uiState.value.currentTrack == null && tracks.isNotEmpty()) {
                val savedId = prefs.getLong("last_track_id", -1L)
                val savedPos = prefs.getLong("last_position_ms", 0L)
                val restoredIdx = tracks.indexOfFirst { it.id == savedId }.let { if (it >= 0) it else 0 }
                val restoredTrack = tracks[restoredIdx]
                val restoredPos = savedPos.coerceIn(0L, restoredTrack.durationMs.coerceAtLeast(1L))
                _playbackProgress.value = PlaybackProgress(restoredPos, restoredTrack.durationMs)
                _uiState.update {
                    it.copy(
                        currentTrack = restoredTrack,
                        queue = tracks,
                        currentQueueIndex = restoredIdx,
                        positionMs = restoredPos,
                        durationMs = restoredTrack.durationMs
                    )
                }
            }
        }
    }

    private fun applyMetadataOverlay() {
        val merged = rawTracks.map { track ->
            val meta = metadataMap[track.id]
            if (meta == null) track else track.copy(
                title = meta.titleOverride ?: track.title,
                artist = meta.artistOverride ?: track.artist,
                album = meta.albumOverride ?: track.album,
                genre = meta.genreOverride ?: track.genre,
                year = meta.yearOverride ?: track.year,
                rating = meta.rating,
                playCount = meta.playCount,
                isLoved = meta.isLoved,
                lyrics = meta.lyrics.ifBlank { track.lyrics }
            )
        }
        _uiState.update { state ->
            val updatedCurrent = state.currentTrack?.let { cur ->
                merged.find { it.id == cur.id } ?: cur
            }
            val updatedQueue = state.queue.map { q -> merged.find { it.id == q.id } ?: q }
            state.copy(tracks = merged, currentTrack = updatedCurrent, queue = updatedQueue)
        }
    }

    private fun startPlaybackTicker() {
        viewModelScope.launch {
            var tickCounter = 0
            while (true) {
                delay(500L)
                val state = _uiState.value
                if (state.isPlaying && state.activeRadioStation == null) {
                    val track = state.currentTrack
                    if (track != null && track.contentUri.isNotBlank()) {
                        val controller = mediaController
                        val pos = controller?.currentPosition?.coerceAtLeast(0L) ?: _playbackProgress.value.positionMs
                        val dur = controller?.duration?.takeIf { it > 0 } ?: track.durationMs
                        _playbackProgress.value = PlaybackProgress(pos, dur)
                        tickCounter++
                        if (tickCounter % 10 == 0) {
                            persistSessionState()
                        }
                    }
                }
            }
        }
    }

    // ---- Full-Queue Playback Controls ----

    fun playTrack(
        track: Track,
        contextQueue: List<Track> = _uiState.value.filteredTracks,
        startPositionMs: Long = 0L
    ) {
        val queue = contextQueue.ifEmpty { listOf(track) }
        val index = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        _playbackProgress.value = PlaybackProgress(startPositionMs, track.durationMs)
        _uiState.update {
            it.copy(
                activeRadioStation = null,
                currentTrack = track,
                queue = queue,
                currentQueueIndex = index,
                positionMs = startPositionMs,
                durationMs = track.durationMs,
                isPlaying = true
            )
        }

        val startAction: () -> Unit = {
            val controller = mediaController
            if (track.contentUri.isBlank()) {
                controller?.stop()
            } else {
                val items = queue.map { buildMediaItem(it) }
                controller?.stop()
                controller?.clearMediaItems()
                controller?.setMediaItems(items, index, startPositionMs)
                controller?.prepare()
                controller?.setPlaybackSpeed(_uiState.value.playbackSpeed)
                applyPlayerModes(controller!!)
                controller.play()
            }
            Unit
        }
        if (mediaController != null) {
            startAction()
        } else {
            pendingPlayAction = startAction
        }

        incrementPlayCount(track)
        persistSessionState()
    }

    fun playRadioStation(station: RadioStation) {
        _playbackProgress.value = PlaybackProgress(0L, 0L)
        _uiState.update {
            it.copy(
                activeRadioStation = station,
                isPlaying = true,
                positionMs = 0L,
                durationMs = 0L
            )
        }
        val mediaItem = MediaItem.Builder()
            .setUri(station.streamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setArtist("MusicBee Radio • ${station.genre}")
                    .setSubtitle(station.genre)
                    .build()
            )
            .build()
        mediaController?.apply {
            stop()
            clearMediaItems()
            setMediaItem(mediaItem)
            prepare()
            play()
        }
    }

    fun togglePlayPause() {
        val state = _uiState.value
        val track = state.currentTrack
        val controller = mediaController
        if (state.activeRadioStation != null || (track != null && track.contentUri.isNotBlank())) {
            if ((controller == null || controller.mediaItemCount == 0) && track != null) {
                playTrack(track, state.queue, startPositionMs = _playbackProgress.value.positionMs)
            } else if (controller?.isPlaying == true) {
                controller.pause()
                _uiState.update { it.copy(isPlaying = false) }
            } else {
                controller?.play()
                _uiState.update { it.copy(isPlaying = true) }
            }
        } else if (track != null) {
            _uiState.update { it.copy(isPlaying = !it.isPlaying) }
        }
    }

    fun nextTrack() {
        val controller = mediaController
        if (controller != null && controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
            return
        }
        val state = _uiState.value
        if (state.autoDjEnabled && state.tracks.isNotEmpty()) {
            val pick = state.tracks.random()
            val extended = state.queue + pick
            playTrack(pick, extended)
        }
    }

    fun previousTrack() {
        val controller = mediaController
        if (controller != null) {
            if (controller.currentPosition > 3000L) {
                controller.seekTo(0L)
            } else if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
            } else {
                controller.seekTo(0L)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val state = _uiState.value
        val dur = _playbackProgress.value.durationMs.takeIf { it > 0L } ?: state.durationMs
        val clamped = positionMs.coerceIn(0L, dur.coerceAtLeast(1L))
        _playbackProgress.value = PlaybackProgress(clamped, dur)
        if (state.currentTrack?.contentUri?.isNotBlank() == true) {
            mediaController?.seekTo(clamped)
        }
    }

    fun addToQueue(track: Track) {
        _uiState.update { it.copy(queue = it.queue + track) }
        mediaController?.let { controller ->
            if (controller.mediaItemCount > 0) {
                controller.addMediaItem(buildMediaItem(track))
            }
        }
    }

    fun removeFromQueue(index: Int) {
        _uiState.update { state ->
            if (index !in state.queue.indices) return@update state
            val mutable = state.queue.toMutableList()
            mutable.removeAt(index)
            val newIdx = when {
                mutable.isEmpty() -> -1
                index < state.currentQueueIndex -> state.currentQueueIndex - 1
                else -> state.currentQueueIndex.coerceAtMost(mutable.lastIndex)
            }
            state.copy(queue = mutable, currentQueueIndex = newIdx)
        }
        mediaController?.let { controller ->
            if (index in 0 until controller.mediaItemCount) {
                controller.removeMediaItem(index)
            }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            if (fromIndex !in state.queue.indices || toIndex !in state.queue.indices || fromIndex == toIndex) {
                return@update state
            }
            val mutable = state.queue.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            val newCurrentIdx = when (state.currentQueueIndex) {
                fromIndex -> toIndex
                in (minOf(fromIndex, toIndex)..maxOf(fromIndex, toIndex)) -> {
                    if (fromIndex < toIndex) state.currentQueueIndex - 1 else state.currentQueueIndex + 1
                }
                else -> state.currentQueueIndex
            }
            state.copy(queue = mutable, currentQueueIndex = newCurrentIdx)
        }
        mediaController?.let { controller ->
            if (fromIndex in 0 until controller.mediaItemCount && toIndex in 0 until controller.mediaItemCount) {
                controller.moveMediaItem(fromIndex, toIndex)
            }
        }
    }

    fun toggleShuffle() {
        _uiState.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
        mediaController?.let { applyPlayerModes(it) }
        persistSessionState()
    }

    fun cycleRepeatMode() {
        _uiState.update {
            val next = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = next)
        }
        mediaController?.let { applyPlayerModes(it) }
        persistSessionState()
    }

    fun toggleAutoDj() {
        _uiState.update { it.copy(autoDjEnabled = !it.autoDjEnabled) }
        persistSessionState()
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(playbackSpeed = speed) }
        mediaController?.setPlaybackSpeed(speed)
    }

    fun setSleepTimer(minutes: Int?) {
        _uiState.update { it.copy(sleepTimerMinutes = minutes) }
        if (minutes != null) {
            viewModelScope.launch {
                delay(minutes * 60_000L)
                if (_uiState.value.sleepTimerMinutes == minutes) {
                    if (_uiState.value.isPlaying) togglePlayPause()
                    _uiState.update { it.copy(sleepTimerMinutes = null) }
                }
            }
        }
    }

    // ---- Library, Search, Ratings, Tags & Playlists ----

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSortOption(option: LibrarySortOption) {
        _uiState.update { it.copy(sortOption = option) }
    }

    fun setRating(track: Track, rating: Float) {
        val existing = metadataMap[track.id]
        val updated = TrackMetadataEntity(
            trackId = track.id,
            titleOverride = existing?.titleOverride,
            artistOverride = existing?.artistOverride,
            albumOverride = existing?.albumOverride,
            genreOverride = existing?.genreOverride,
            yearOverride = existing?.yearOverride,
            rating = rating.coerceIn(0f, 5f),
            playCount = existing?.playCount ?: track.playCount,
            isLoved = existing?.isLoved ?: track.isLoved,
            lyrics = existing?.lyrics ?: track.lyrics,
            dirtyForSync = false
        )
        viewModelScope.launch { dao.upsertMetadata(updated) }
    }

    fun toggleLove(track: Track) {
        val existing = metadataMap[track.id]
        val updated = TrackMetadataEntity(
            trackId = track.id,
            titleOverride = existing?.titleOverride,
            artistOverride = existing?.artistOverride,
            albumOverride = existing?.albumOverride,
            genreOverride = existing?.genreOverride,
            yearOverride = existing?.yearOverride,
            rating = existing?.rating ?: track.rating,
            playCount = existing?.playCount ?: track.playCount,
            isLoved = !(existing?.isLoved ?: track.isLoved),
            lyrics = existing?.lyrics ?: track.lyrics,
            dirtyForSync = false
        )
        viewModelScope.launch { dao.upsertMetadata(updated) }
    }

    fun saveTrackTags(
        track: Track,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: Int,
        lyrics: String
    ) {
        val existing = metadataMap[track.id]
        val updated = TrackMetadataEntity(
            trackId = track.id,
            titleOverride = title.ifBlank { track.title },
            artistOverride = artist.ifBlank { track.artist },
            albumOverride = album.ifBlank { track.album },
            genreOverride = genre.ifBlank { track.genre },
            yearOverride = year,
            rating = existing?.rating ?: track.rating,
            playCount = existing?.playCount ?: track.playCount,
            isLoved = existing?.isLoved ?: track.isLoved,
            lyrics = lyrics,
            dirtyForSync = false
        )
        viewModelScope.launch {
            dao.upsertMetadata(updated)
            AudioTagHelper.writeSidecarLyricsIfPossible(track.filePath, lyrics)
        }
    }

    private fun incrementPlayCount(track: Track) {
        val existing = metadataMap[track.id]
        val updated = TrackMetadataEntity(
            trackId = track.id,
            titleOverride = existing?.titleOverride,
            artistOverride = existing?.artistOverride,
            albumOverride = existing?.albumOverride,
            genreOverride = existing?.genreOverride,
            yearOverride = existing?.yearOverride,
            rating = existing?.rating ?: track.rating,
            playCount = (existing?.playCount ?: track.playCount) + 1,
            isLoved = existing?.isLoved ?: track.isLoved,
            lyrics = existing?.lyrics ?: track.lyrics,
            dirtyForSync = false
        )
        viewModelScope.launch { dao.upsertMetadata(updated) }
    }

    fun createPlaylist(name: String, description: String, initialTrackIds: List<Long> = emptyList()) {
        if (name.isBlank()) return
        viewModelScope.launch {
            dao.upsertPlaylist(
                PlaylistEntity(
                    name = name.trim(),
                    description = description.trim(),
                    trackIdsCsv = initialTrackIds.joinToString(",")
                )
            )
        }
    }

    fun addTrackToPlaylist(playlist: Playlist, trackId: Long) {
        if (playlist.isSmart) return
        val updatedIds = (playlist.trackIds + trackId).distinct()
        viewModelScope.launch {
            dao.upsertPlaylist(
                PlaylistEntity(
                    id = playlist.id,
                    name = playlist.name,
                    description = playlist.description,
                    trackIdsCsv = updatedIds.joinToString(",")
                )
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { dao.deletePlaylist(playlistId) }
    }

    // ---- Equalizer & DSP ----

    fun toggleEqualizer(enabled: Boolean) = updateEq { it.copy(enabled = enabled) }

    fun selectEqPreset(presetName: String) {
        val levels = EqualizerState.PRESETS[presetName] ?: return
        updateEq { it.copy(presetName = presetName, bandLevelsDb = levels) }
    }

    fun setEqBand(bandIndex: Int, levelDb: Float) {
        updateEq { eq ->
            val updated = eq.bandLevelsDb.toMutableList()
            if (bandIndex in updated.indices) {
                updated[bandIndex] = levelDb.coerceIn(-12f, 12f)
            }
            eq.copy(presetName = "Custom", bandLevelsDb = updated)
        }
    }

    fun setPreamp(db: Float) = updateEq { it.copy(preampDb = db.coerceIn(-6f, 6f)) }
    fun setBassBoost(strength: Float) = updateEq { it.copy(bassBoostStrength = strength.coerceIn(0f, 1f)) }
    fun setVirtualizer(strength: Float) = updateEq { it.copy(virtualizerStrength = strength.coerceIn(0f, 1f)) }
    fun setReplayGainMode(mode: ReplayGainMode) = updateEq { it.copy(replayGainMode = mode) }
    fun setGapless(enabled: Boolean) = updateEq { it.copy(gaplessEnabled = enabled) }
    fun setCrossfadeSeconds(seconds: Float) = updateEq { it.copy(crossfadeSeconds = seconds.coerceIn(0f, 10f)) }

    private fun updateEq(transform: (EqualizerState) -> EqualizerState) {
        _uiState.update { state ->
            val newEq = transform(state.equalizer)
            MusicBeePlaybackService.applyEqualizerState(newEq)
            state.copy(equalizer = newEq)
        }
        persistSessionState()
    }

    // ---- Open Streaming (Subsonic / Jellyfin / Podcasts) & Spotify ----

    fun connectOpenServer(type: OpenServerType, url: String, username: String, password: String) {
        viewModelScope.launch {
            openStreamingClient.connectOpenServer(type, url, username, password)
        }
    }

    fun disconnectOpenServer() = openStreamingClient.disconnectServer()

    fun loadPodcastFeed(url: String) {
        viewModelScope.launch {
            openStreamingClient.loadPodcastFeed(url)
        }
    }

    fun playPodcastEpisode(episode: PodcastEpisode) {
        val asTrack = Track(
            id = (episode.id.hashCode().toLong() and 0x7FFFFFFFL) + 30_000_000L,
            title = episode.title,
            artist = episode.feedTitle,
            album = "Podcasts",
            genre = "Podcast",
            durationMs = episode.durationMs,
            bitrateKbps = 128,
            format = "PODCAST",
            contentUri = episode.audioUrl,
            artworkUri = episode.artworkUrl,
            isSampleTrack = false
        )
        playTrack(asTrack, listOf(asTrack))
    }

    fun handleSpotifyCallback(uri: Uri) {
        viewModelScope.launch {
            spotifyClient.handleAuthCallback(uri)
        }
    }

    fun refreshSpotifyTracks() {
        viewModelScope.launch {
            spotifyClient.refreshLikedTracks()
        }
    }

    fun playSpotifyTrack(track: SpotifyTrackItem) {
        viewModelScope.launch {
            spotifyClient.playSpotifyUri(track)
        }
    }

    fun disconnectSpotify() = spotifyClient.disconnect()

    // ---- Zero-Cost Online Music (Openverse + Audius + Radio Browser) ----

    fun ensureOnlineCatalogLoaded() {
        val current = _onlineState.value
        if (current.radioStations.isEmpty() && !current.isLoadingRadio) {
            loadRadioBrowserFilter(current.selectedRadioFilter)
        }
        if (current.openverseTracks.isEmpty() && !current.isLoadingOpenverse) {
            loadOpenverseCategory(current.selectedOpenverseCategory)
        }
        if (current.audiusTracks.isEmpty() && !current.isLoadingAudius) {
            loadAudiusGenre(current.selectedAudiusGenre)
        }
    }

    fun onOnlineSearchQueryChanged(query: String, tabIndex: Int) {
        _onlineState.update {
            when (tabIndex) {
                0 -> it.copy(radioSearchQuery = query)
                1 -> it.copy(openverseSearchQuery = query)
                2 -> it.copy(audiusSearchQuery = query)
                else -> it
            }
        }
        onlineSearchDebounceJob?.cancel()
        onlineSearchDebounceJob = viewModelScope.launch {
            delay(400L) // 400ms debounce to protect free quotas
            val trimmed = query.trim()
            if (trimmed.length >= 2) {
                onlineDao.upsertSearch(RecentOnlineSearchEntity(trimmed))
            }
            val current = _onlineState.value
            when (tabIndex) {
                0 -> if (trimmed.isBlank()) loadRadioBrowserFilter(current.selectedRadioFilter) else searchRadioBrowser(trimmed, current.selectedRadioFilter)
                1 -> if (trimmed.isBlank()) loadOpenverseCategory(current.selectedOpenverseCategory) else searchOpenverse(trimmed, current.selectedOpenverseCategory)
                2 -> if (trimmed.isBlank()) loadAudiusGenre(current.selectedAudiusGenre) else searchAudius(trimmed, current.selectedAudiusGenre)
            }
        }
    }

    fun loadOpenverseCategory(category: String) {
        openverseLoadJob?.cancel()
        val activeQuery = _onlineState.value.openverseSearchQuery.trim()
        _onlineState.update { it.copy(selectedOpenverseCategory = category, isLoadingOpenverse = true, openverseError = null) }
        openverseLoadJob = viewModelScope.launch {
            val res = if (activeQuery.isNotBlank()) {
                openverseProvider.search(activeQuery, category)
            } else {
                openverseProvider.fetchFeatured(category)
            }
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update {
                    it.copy(openverseTracks = list, isLoadingOpenverse = false, openverseError = null)
                }
            }.onFailure { err ->
                _onlineState.update {
                    it.copy(isLoadingOpenverse = false, openverseError = err.message ?: "Openverse unavailable")
                }
            }
        }
    }

    private fun searchOpenverse(query: String, category: String) {
        openverseLoadJob?.cancel()
        _onlineState.update { it.copy(isLoadingOpenverse = true, openverseError = null) }
        openverseLoadJob = viewModelScope.launch {
            val res = openverseProvider.search(query, category)
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update { it.copy(openverseTracks = list, isLoadingOpenverse = false, openverseError = null) }
            }.onFailure { err ->
                _onlineState.update { it.copy(isLoadingOpenverse = false, openverseError = err.message) }
            }
        }
    }

    fun loadAudiusGenre(genre: String) {
        audiusLoadJob?.cancel()
        val activeQuery = _onlineState.value.audiusSearchQuery.trim()
        _onlineState.update { it.copy(selectedAudiusGenre = genre, isLoadingAudius = true, audiusError = null) }
        audiusLoadJob = viewModelScope.launch {
            val res = if (activeQuery.isNotBlank()) {
                audiusProvider.search(activeQuery, genre)
            } else {
                audiusProvider.fetchFeatured(genre)
            }
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update {
                    it.copy(audiusTracks = list, isLoadingAudius = false, audiusError = null)
                }
            }.onFailure { err ->
                _onlineState.update {
                    it.copy(isLoadingAudius = false, audiusError = err.message ?: "Audius unavailable")
                }
            }
        }
    }

    private fun searchAudius(query: String, genre: String) {
        audiusLoadJob?.cancel()
        _onlineState.update { it.copy(isLoadingAudius = true, audiusError = null) }
        audiusLoadJob = viewModelScope.launch {
            val res = audiusProvider.search(query, genre)
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update { it.copy(audiusTracks = list, isLoadingAudius = false, audiusError = null) }
            }.onFailure { err ->
                _onlineState.update { it.copy(isLoadingAudius = false, audiusError = err.message) }
            }
        }
    }

    fun loadRadioBrowserFilter(filter: String) {
        radioLoadJob?.cancel()
        val activeQuery = _onlineState.value.radioSearchQuery.trim()
        _onlineState.update { it.copy(selectedRadioFilter = filter, isLoadingRadio = true, radioError = null) }
        radioLoadJob = viewModelScope.launch {
            val res = if (activeQuery.isNotBlank()) {
                radioBrowserProvider.search(activeQuery, filter)
            } else {
                radioBrowserProvider.fetchFeatured(filter)
            }
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update {
                    it.copy(
                        radioStations = list,
                        isLoadingRadio = false,
                        radioError = null,
                        activeRadioMirror = radioBrowserProvider.activeMirrorHost
                    )
                }
            }.onFailure { err ->
                _onlineState.update {
                    it.copy(isLoadingRadio = false, radioError = err.message ?: "Radio Browser unreachable")
                }
            }
        }
    }

    private fun searchRadioBrowser(query: String, filter: String) {
        radioLoadJob?.cancel()
        _onlineState.update { it.copy(isLoadingRadio = true, radioError = null) }
        radioLoadJob = viewModelScope.launch {
            val res = radioBrowserProvider.search(query, filter)
            res.onSuccess { list ->
                list.forEach { onlineTrackRegistry[it.numericId] = it }
                _onlineState.update {
                    it.copy(
                        radioStations = list,
                        isLoadingRadio = false,
                        radioError = null,
                        activeRadioMirror = radioBrowserProvider.activeMirrorHost
                    )
                }
            }.onFailure { err ->
                _onlineState.update { it.copy(isLoadingRadio = false, radioError = err.message) }
            }
        }
    }

    fun playUnifiedTrack(unified: UnifiedTrack, contextList: List<UnifiedTrack>) {
        viewModelScope.launch {
            // Re-resolve stream URL freshly from stable source + sourceTrackId (prevents expired URL errors)
            val resolvedUrl = when (unified.source) {
                TrackSource.OPENVERSE -> openverseProvider.resolveStreamUrl(unified)
                TrackSource.AUDIUS -> audiusProvider.resolveStreamUrl(unified)
                TrackSource.RADIO_BROWSER -> radioBrowserProvider.resolveStreamUrl(unified)
                else -> unified.streamUrl
            }
            val freshUnified = unified.copy(streamUrl = resolvedUrl)
            onlineTrackRegistry[freshUnified.numericId] = freshUnified

            val playableQueue = contextList.map { item ->
                val resolvedItem = if (item.stableKey == freshUnified.stableKey) freshUnified else item
                onlineTrackRegistry[resolvedItem.numericId] = resolvedItem
                LocalAudioBridge.toPlayableTrack(resolvedItem)
            }
            val playableTarget = LocalAudioBridge.toPlayableTrack(freshUnified)
            playTrack(playableTarget, playableQueue)
        }
    }

    fun addUnifiedTrackToQueue(unified: UnifiedTrack) {
        viewModelScope.launch {
            val resolvedUrl = when (unified.source) {
                TrackSource.OPENVERSE -> openverseProvider.resolveStreamUrl(unified)
                TrackSource.AUDIUS -> audiusProvider.resolveStreamUrl(unified)
                TrackSource.RADIO_BROWSER -> radioBrowserProvider.resolveStreamUrl(unified)
                else -> unified.streamUrl
            }
            val fresh = unified.copy(streamUrl = resolvedUrl)
            onlineTrackRegistry[fresh.numericId] = fresh
            addToQueue(LocalAudioBridge.toPlayableTrack(fresh))
        }
    }

    fun toggleOnlineFavorite(track: UnifiedTrack) {
        viewModelScope.launch {
            if (onlineDao.isFavorite(track.stableKey)) {
                onlineDao.deleteFavorite(track.stableKey)
            } else {
                onlineDao.insertFavorite(OnlineFavoriteEntity.fromUnifiedTrack(track))
            }
        }
    }

    fun saveCustomAudiusApiKey(key: String) {
        audiusProvider.saveCustomApiKey(key)
        _onlineState.update { it.copy(hasAudiusApiKey = audiusProvider.hasApiKey()) }
        loadAudiusGenre(_onlineState.value.selectedAudiusGenre)
    }

    fun dismissOnlinePrivacyNotice() {
        prefs.edit().putBoolean("online_privacy_dismissed", true).apply()
        _onlineState.update { it.copy(privacyNoticeDismissed = true) }
    }

    fun getLicenseForTrack(track: Track?): LicenseInfo? {
        if (track == null) return null
        return onlineTrackRegistry[track.id]?.license ?: LocalAudioBridge.fromLocalTrack(track).license
    }

    fun clearPlaybackNotice() = MusicBeePlaybackService.clearPlaybackNotice()

    // ---- Settings ----

    fun setSkin(skin: AppSkin) {
        _uiState.update { it.copy(skin = skin) }
        persistSessionState()
    }

    override fun onCleared() {
        persistSessionState()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
