package com.musicbee.mobile.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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
import com.musicbee.mobile.widget.MusicBeeWidgetProvider
import kotlin.math.pow

/**
 * Foreground Media3 MediaLibraryService providing:
 * - Gapless full-queue playback & lock-screen / Bluetooth AVRCP controls
 * - Android MediaStyle notification (compatible with Last.fm Android app)
 * - Hardware 10-band AudioFX EQ & real ReplayGain loudness normalization
 * - Android Auto browse tree (Root -> All Tracks)
 * - Live Home Screen Widget updates & transport intents
 */
class MusicBeePlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer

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

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        activePlayerRef = player

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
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
                applyReplayGainToPlayer(player)
                pushWidgetUpdate()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                pushWidgetUpdate()
            }
        })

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
