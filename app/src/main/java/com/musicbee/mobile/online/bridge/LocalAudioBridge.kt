package com.musicbee.mobile.online.bridge

import com.musicbee.mobile.data.model.Track
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack

/**
 * Read-only adapter mapping between existing local library Tracks and UnifiedTrack.
 * Leaves all local file scanning, storage permissions, and Room musicbee_mobile.db untouched.
 */
object LocalAudioBridge {

    fun fromLocalTrack(track: Track): UnifiedTrack = UnifiedTrack(
        source = TrackSource.LOCAL,
        sourceTrackId = track.id.toString(),
        title = track.title,
        artist = track.artist,
        album = track.album,
        genre = track.genre,
        durationMs = track.durationMs,
        artworkUrl = track.artworkUri,
        streamUrl = track.contentUri,
        format = track.format,
        bitrateKbps = track.bitrateKbps,
        isLiveStream = false,
        license = LicenseInfo(
            providerName = "Local Device Library",
            licenseType = "Personal Local File",
            attributionText = "${track.title} — ${track.artist} (stored on device)",
            sourceUrl = "",
            isDownloadable = false
        )
    )

    fun toPlayableTrack(unified: UnifiedTrack): Track = Track(
        id = unified.numericId,
        title = unified.title,
        artist = unified.artist,
        album = unified.album.ifBlank { unified.license.providerName },
        genre = unified.genre.ifBlank { unified.source.displayName },
        durationMs = unified.durationMs,
        bitrateKbps = unified.bitrateKbps,
        format = unified.format,
        contentUri = unified.streamUrl,
        artworkUri = unified.artworkUrl,
        artworkColorHex = when (unified.source) {
            TrackSource.AUDIUS -> 0xFF4B1D7FL
            TrackSource.RADIO_BROWSER -> 0xFF164A5BL
            else -> 0xFF3A2908L
        },
        isSampleTrack = false
    )
}
