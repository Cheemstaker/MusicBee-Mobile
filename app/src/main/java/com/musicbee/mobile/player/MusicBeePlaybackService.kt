package com.musicbee.mobile.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.musicbee.mobile.MainActivity
import com.musicbee.mobile.data.model.EqualizerState
import com.musicbee.mobile.data.model.ReplayGainMode
import com.musicbee.mobile.online.provider.OnlineHttpFactory
import com.musicbee.mobile.widget.MusicBeeWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * Foreground Media3 MediaLibraryService providing:
 * - Unified local (FLAC/MP3/WAV) + online (Audius / Radio Browser / HLS / Podcasts) playback
 * - OkHttpDataSource with redirects, 8s/15s timeouts, custom User-Agent, and WAKE_MODE_NETWORK
 * - ConnectivityManager auto-recovery on network drop & 404/410 auto-skip
 * - Hardware 10-band AudioFX EQ & real ReplayGain loudness normalization
 * - Android Auto browse tree & live Home Screen Widget updates
 */
class MusicBeePlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pausedForNetworkDrop: Boolean = false
    private var resumePositionOnReconnectMs: Long = 0L

    companion object {
        const val EXTRA_RG_TRACK_DB = "rg_track_db"
        const val EXTRA_RG_ALBUM_DB = "rg_album_db"
        const val ACTION_WIDGET_PLAY_PAUSE = "com.musicbee.mobile.action.WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "com.musicbee.mobile.action.WIDGET_NEXT"
        const val ACTION_WIDGET_PREV = "com.musicbee.mobile.action.WIDGET_PREV"

        private const val ROOT_ID = "musicbee_root"
        private const val ALL_TRACKS_ID = "musicbee_all_tracks"

        private val eqController = AudioEqualizerController()
        @Volatile
        private var latestEqState: EqualizerState = EqualizerState()
        @Volatile
        private var currentAudioSessionId: Int = 0
        @Volatile
        private var activePlayerRef: ExoPlayer? = null
        @Volatile
        var browseableTracks: List<MediaItem> = emptyList()

        private val _isBuffering = MutableStateFlow(false)
        val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

        private val _playbackNotice = MutableStateFlow<String?>(null)
        val playbackNotice: StateFlow<String?> = _playbackNotice.asStateFlow()

        fun clearPlaybackNotice() {
            _playbackNotice.value = null
        }

        fun applyEqualizerState(state: EqualizerState) {
            latestEqState = state
            if (currentAudioSessionId != 0) {
                eqController.applyState(state)
            }
            activePlayerRef?.let { applyReplayGainToPlayer(it) }
        }

        private fun applyReplayGainToPlayer(exo: ExoPlayer) {
            val mode = latestEqState.replayGainMode
            if (mode == ReplayGainMode.OFF) {
                exo.volume = 1.0f
                return
            }
            val extras: Bundle? = exo.currentMediaItem?.mediaMetadata?.extras
            val gainDb = when (mode) {
                ReplayGainMode.TRACK -> extras?.takeIf { it.containsKey(EXTRA_RG_TRACK_DB) }?.getFloat(EXTRA_RG_TRACK_DB)
                ReplayGainMode.ALBUM -> extras?.takeIf { it.containsKey(EXTRA_RG_ALBUM_DB) }?.getFloat(EXTRA_RG_ALBUM_DB)
                    ?: extras?.takeIf { it.containsKey(EXTRA_RG_TRACK_DB) }?.getFloat(EXTRA_RG_TRACK_DB)
                ReplayGainMode.OFF -> null
            }
            val linearVolume = if (gainDb != null) {
                10.0.pow(gainDb.toDouble() / 20.0).toFloat().coerceIn(0.15f, 1.0f)
            } else {
                1.0f
            }
            exo.volume = linearVolume
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this))

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Shared OkHttpDataSource (redirects + timeouts + User-Agent) wrapped by DefaultDataSource for local + online + HLS
        val okHttpFactory = OkHttpDataSource.Factory(OnlineHttpFactory.sharedClient)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        activePlayerRef = player

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = (playbackState == Player.STATE_BUFFERING)
                if (playbackState == Player.STATE_READY) {
                    _playbackNotice.value = null
                    pausedForNetworkDrop = false
                    val sid = player.audioSessionId
                    if (sid != 0 && sid != currentAudioSessionId) {
                        currentAudioSessionId = sid
                        eqController.attachToSession(sid, latestEqState)
                    } else if (sid != 0) {
                        eqController.applyState(latestEqState)
                    }
                    applyReplayGainToPlayer(player)
                }
                pushWidgetUpdate()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                _playbackNotice.value = null
                applyReplayGainToPlayer(player)
                pushWidgetUpdate()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                pushWidgetUpdate()
            }

            override fun onPlayerError(error: PlaybackException) {
                _isBuffering.value = false
                val cause = error.cause
                when {
                    cause is HttpDataSource.InvalidResponseCodeException && (cause.responseCode == 404 || cause.responseCode == 410) -> {
                        _playbackNotice.value = "Track no longer available — skipping"
                        if (player.hasNextMediaItem()) {
                            player.seekToNextMediaItem()
                            player.prepare()
                            player.play()
                        }
                    }
                    cause is HttpDataSource.InvalidResponseCodeException -> {
                        _playbackNotice.value = "Stream error (HTTP ${cause.responseCode}). Try another track or Live Radio."
                    }
                    isStreamingCurrentItem() -> {
                        pausedForNetworkDrop = true
                        resumePositionOnReconnectMs = player.currentPosition.coerceAtLeast(0L)
                        _playbackNotice.value = "Waiting for connection…"
                    }
                    else -> {
                        _playbackNotice.value = "Playback error: ${error.message ?: "Unable to play item"}"
                    }
                }
            }
        })

        registerNetworkRecoveryCallback()

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val metadataAwarePlayer = object : ForwardingPlayer(player) {
            override fun getMediaMetadata(): MediaMetadata {
                val base = super.getMediaMetadata()
                val itemMeta = currentMediaItem?.mediaMetadata ?: return base
                val title = base.title?.takeIf { it.isNotBlank() } ?: itemMeta.title
                val artist = base.artist?.takeIf { it.isNotBlank() } ?: itemMeta.artist
                val album = base.albumTitle?.takeIf { it.isNotBlank() } ?: itemMeta.albumTitle
                return base.buildUpon()
                    .setTitle(title)
                    .setDisplayTitle(title)
                    .setArtist(artist)
                    .setSubtitle(artist)
                    .setAlbumArtist(base.albumArtist ?: itemMeta.albumArtist ?: artist)
                    .setAlbumTitle(album)
                    .setDescription(album)
                    .setArtworkUri(base.artworkUri ?: itemMeta.artworkUri)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            }
        }

        val libraryCallback = object : MediaLibrarySession.Callback {
            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val root = MediaItem.Builder()
                    .setMediaId(ROOT_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("MusicBee Mobile")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(LibraryResult.ofItem(root, params))
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                val items = when (parentId) {
                    ROOT_ID -> listOf(
                        MediaItem.Builder()
                            .setMediaId(ALL_TRACKS_ID)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle("All Tracks")
                                    .setIsBrowsable(true)
                                    .setIsPlayable(false)
                                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                                    .build()
                            )
                            .build()
                    )
                    ALL_TRACKS_ID -> browseableTracks
                    else -> emptyList()
                }
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
        }

        mediaLibrarySession = MediaLibrarySession.Builder(this, metadataAwarePlayer, libraryCallback)
            .setId("musicbee_playback_session")
            .setSessionActivity(openAppIntent)
            .build()
    }

    private fun isStreamingCurrentItem(): Boolean {
        val scheme = player.currentMediaItem?.localConfiguration?.uri?.scheme?.lowercase()
        return scheme == "http" || scheme == "https"
    }

    private fun registerNetworkRecoveryCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    mainHandler.post {
                        if (isStreamingCurrentItem() && player.isPlaying) {
                            pausedForNetworkDrop = true
                            resumePositionOnReconnectMs = player.currentPosition.coerceAtLeast(0L)
                            player.pause()
                            _playbackNotice.value = "Waiting for connection…"
                        }
                    }
                }

                override fun onAvailable(network: Network) {
                    mainHandler.post {
                        if (pausedForNetworkDrop && isStreamingCurrentItem()) {
                            pausedForNetworkDrop = false
                            _playbackNotice.value = "Reconnected — resuming stream"
                            player.prepare()
                            if (resumePositionOnReconnectMs > 0L && !player.isCurrentMediaItemLive) {
                                player.seekTo(resumePositionOnReconnectMs)
                            }
                            player.play()
                        }
                    }
                }
            }
            networkCallback = callback
            cm.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WIDGET_PLAY_PAUSE -> {
                if (player.isPlaying) player.pause() else if (player.mediaItemCount > 0) player.play()
            }
            ACTION_WIDGET_NEXT -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()
            ACTION_WIDGET_PREV -> if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    private fun pushWidgetUpdate() {
        val meta = player.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "MusicBee Mobile"
        val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Tap to play music"
        MusicBeeWidgetProvider.updateAllWidgets(
            context = this,
            title = title,
            artist = artist,
            isPlaying = player.isPlaying
        )
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val sessionPlayer = mediaLibrarySession?.player
        if (sessionPlayer == null || !sessionPlayer.playWhenReady || sessionPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        networkCallback?.let { cb ->
            try {
                connectivityManager?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        eqController.release()
        currentAudioSessionId = 0
        activePlayerRef = null
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }
}
