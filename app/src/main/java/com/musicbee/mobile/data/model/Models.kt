package com.musicbee.mobile.data.model

enum class AppSkin(val displayName: String, val subtitle: String) {
    DARK_HONEY("Dark Honey", "Signature obsidian with MusicBee amber gold"),
    AMOLED_PITCH("AMOLED Pitch", "True black background for OLED displays"),
    CLASSIC_SLATE("Classic Slate", "Desktop MusicBee dark slate & cobalt blue"),
    WARM_LIGHT("Warm Light", "Clean daylight paper theme with amber accents")
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

enum class ReplayGainMode(val label: String) {
    OFF("Off"),
    TRACK("Track"),
    ALBUM("Album")
}

enum class LibrarySortOption(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    YEAR("Year"),
    RATING("Rating"),
    RECENTLY_ADDED("Recently Added")
}

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = artist,
    val genre: String = "Unknown",
    val year: Int = 2024,
    val trackNumber: Int = 1,
    val durationMs: Long,
    val bitrateKbps: Int = 320,
    val format: String = "FLAC",
    val contentUri: String = "",
    val filePath: String = "",
    val folderPath: String = "",
    val artworkUri: String? = null,
    val artworkColorHex: Long = 0xFF3A2908,
    val rating: Float = 0f, // 0.0 to 5.0 in 0.5 increments (MusicBee style)
    val playCount: Int = 0,
    val isLoved: Boolean = false,
    val lyrics: String = "",
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val dateAddedSec: Long = 0L,
    val isSampleTrack: Boolean = false
) {
    val isLossless: Boolean
        get() = format.uppercase() in setOf("FLAC", "ALAC", "WAV", "DSD", "APE")

    val qualityLabel: String
        get() = if (bitrateKbps > 0) "${format.uppercase()} • ${bitrateKbps} kbps" else format.uppercase()
}

data class AlbumSummary(
    val name: String,
    val artist: String,
    val year: Int,
    val trackCount: Int,
    val artworkUri: String?,
    val accentColorHex: Long,
    val tracks: List<Track>
)

data class ArtistSummary(
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val tracks: List<Track>
)

data class GenreSummary(
    val name: String,
    val trackCount: Int,
    val tracks: List<Track>
)

data class FolderSummary(
    val name: String,
    val path: String,
    val trackCount: Int,
    val tracks: List<Track>
)

data class LrcLine(
    val timeMs: Long,
    val text: String
)

enum class OpenServerType(val label: String) {
    SUBSONIC("Subsonic / Navidrome"),
    JELLYFIN("Jellyfin")
}

data class PodcastFeed(
    val url: String,
    val title: String,
    val author: String = "",
    val artworkUrl: String? = null
)

data class PodcastEpisode(
    val id: String,
    val feedTitle: String,
    val title: String,
    val audioUrl: String,
    val durationMs: Long = 0L,
    val pubDate: String = "",
    val artworkUrl: String? = null
)

data class OpenServerState(
    val serverType: OpenServerType = OpenServerType.SUBSONIC,
    val serverUrl: String = "",
    val username: String = "",
    val isConnected: Boolean = false,
    val isLoading: Boolean = false,
    val statusMessage: String = "Connect a Navidrome, Subsonic, or Jellyfin server",
    val tracks: List<Track> = emptyList()
)

data class SpotifyTrackItem(
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String? = null
)

data class SpotifyState(
    val clientId: String = "",
    val isConnected: Boolean = false,
    val isLoading: Boolean = false,
    val displayName: String = "",
    val statusMessage: String = "Enter your free Spotify Client ID to connect (Spotify Premium required for playback)",
    val tracks: List<SpotifyTrackItem> = emptyList()
)

data class Playlist(
    val id: Long,
    val name: String,
    val description: String = "",
    val isSmart: Boolean = false,
    val trackIds: List<Long> = emptyList()
)

data class RadioStation(
    val id: String,
    val name: String,
    val genre: String,
    val bitrate: String,
    val streamUrl: String
)

data class EqualizerState(
    val enabled: Boolean = true,
    val presetName: String = "Flat",
    // 10 MusicBee standard EQ bands: 31Hz, 62Hz, 125Hz, 250Hz, 500Hz, 1kHz, 2kHz, 4kHz, 8kHz, 16kHz
    // Values in dB from -12f to +12f
    val bandLevelsDb: List<Float> = List(10) { 0f },
    val preampDb: Float = 0f,
    val bassBoostStrength: Float = 0.2f, // 0f..1f
    val virtualizerStrength: Float = 0.1f, // 0f..1f
    val replayGainMode: ReplayGainMode = ReplayGainMode.ALBUM,
    val gaplessEnabled: Boolean = true,
    val crossfadeSeconds: Float = 0f // 0..10s
) {
    companion object {
        val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

        val PRESETS: Map<String, List<Float>> = linkedMapOf(
            "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Bass Boost" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 1f, 2f),
            "Rock" to listOf(4.5f, 3.5f, 2f, -1f, -1.5f, 0.5f, 2.5f, 4f, 4.5f, 4f),
            "Jazz" to listOf(3f, 2f, 1f, 2f, -1.5f, -1.5f, 0f, 1.5f, 3f, 4f),
            "Classical" to listOf(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3.5f, 4.5f),
            "Vocal" to listOf(-2f, -1.5f, 0f, 2.5f, 4f, 4.5f, 3.5f, 1.5f, 0f, -1f),
            "Electronic" to listOf(5f, 4.5f, 2f, 0f, -2f, 1f, 2.5f, 4f, 5f, 4.5f),
            "Acoustic" to listOf(3f, 2.5f, 1.5f, 1f, 2f, 1.5f, 2.5f, 3f, 2.5f, 1.5f)
        )
    }
}
