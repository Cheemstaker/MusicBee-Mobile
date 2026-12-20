package com.musicbee.mobile.online.model

enum class TrackSource(val displayName: String) {
    LOCAL("Local Library"),
    OPENVERSE("Openverse CC"),
    AUDIUS("Audius"),
    RADIO_BROWSER("Radio Browser"),
    OPEN_SERVER("Open Server"),
    PODCAST("Podcast RSS")
}

data class LicenseInfo(
    val providerName: String,
    val licenseType: String,
    val attributionText: String,
    val sourceUrl: String = "",
    val isDownloadable: Boolean = false
)

data class UnifiedTrack(
    val source: TrackSource,
    val sourceTrackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val genre: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val streamUrl: String = "",
    val format: String = "STREAM",
    val bitrateKbps: Int = 0,
    val country: String = "",
    val isLiveStream: Boolean = false,
    val license: LicenseInfo
) {
    val stableKey: String
        get() = "${source.name}:$sourceTrackId"

    val numericId: Long
        get() = (stableKey.hashCode().toLong() and 0x7FFFFFFFL) + when (source) {
            TrackSource.LOCAL -> 0L
            TrackSource.OPENVERSE -> 45_000_000L
            TrackSource.AUDIUS -> 50_000_000L
            TrackSource.RADIO_BROWSER -> 60_000_000L
            TrackSource.OPEN_SERVER -> 70_000_000L
            TrackSource.PODCAST -> 80_000_000L
        }
}

data class OnlineMusicUiState(
    val radioSearchQuery: String = "",
    val openverseSearchQuery: String = "",
    val audiusSearchQuery: String = "",
    val selectedOpenverseCategory: String = "Chill",
    val selectedAudiusGenre: String = "Trending",
    val selectedRadioFilter: String = "India",
    val openverseTracks: List<UnifiedTrack> = emptyList(),
    val audiusTracks: List<UnifiedTrack> = emptyList(),
    val radioStations: List<UnifiedTrack> = emptyList(),
    val favoriteTracks: List<UnifiedTrack> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val isLoadingOpenverse: Boolean = false,
    val isLoadingAudius: Boolean = false,
    val isLoadingRadio: Boolean = false,
    val openverseError: String? = null,
    val audiusError: String? = null,
    val radioError: String? = null,
    val activeRadioMirror: String = "all.api.radio-browser.info",
    val hasAudiusApiKey: Boolean = false,
    val privacyNoticeDismissed: Boolean = false
) {
    companion object {
        val OPENVERSE_CATEGORIES = listOf(
            "All", "Chill", "Ambient", "Classical", "Piano", "Jazz",
            "Electronic", "Acoustic", "Lo-Fi", "Rock", "Cinematic"
        )
        val AUDIUS_GENRES = listOf(
            "Trending", "Electronic", "Hip-Hop/Rap", "Lo-Fi", "Ambient",
            "Rock", "Jazz", "Pop", "Classical", "Alternative"
        )
        val RADIO_FILTERS = listOf(
            "India", "Global Top", "Bollywood", "Tamil", "Lo-Fi",
            "Jazz", "Electronic", "Rock", "Classical", "Ambient"
        )
    }
}
