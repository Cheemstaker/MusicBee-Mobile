package com.musicbee.mobile.data.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.musicbee.mobile.data.model.RadioStation
import com.musicbee.mobile.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MediaStoreScanner(private val context: Context) {

    suspend fun scanDeviceAudio(): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA
        )

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 15000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        try {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                val artworkBaseUri = Uri.parse("content://media/external/audio/albumart")

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Track"
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol)?.takeIf { it != "<unknown>" } ?: "Unknown Album"
                    val albumId = cursor.getLong(albumIdCol)
                    val year = cursor.getInt(yearCol)
                    val trackNum = cursor.getInt(trackCol) % 1000
                    val duration = cursor.getLong(durationCol)
                    val mime = cursor.getString(mimeCol) ?: ""
                    val dateAdded = cursor.getLong(dateCol)
                    val filePath = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    val fileObj = if (filePath.isNotBlank()) File(filePath) else null
                    val folderPath = fileObj?.parent ?: "Device Music"

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    val artworkUri = ContentUris.withAppendedId(artworkBaseUri, albumId).toString()
                    val format = detectFormatFromMime(mime)
                    val rg = fileObj?.let { AudioTagHelper.readReplayGain(it) } ?: ReplayGainInfo()
                    val lrc = fileObj?.let { AudioTagHelper.readSidecarLyrics(it) } ?: ""

                    tracks.add(
                        Track(
                            id = id,
                            title = title,
                            artist = artist,
                            album = album,
                            year = if (year > 0) year else 2024,
                            trackNumber = if (trackNum > 0) trackNum else 1,
                            durationMs = duration,
                            bitrateKbps = if (format == "FLAC") 960 else 320,
                            format = format,
                            contentUri = contentUri,
                            filePath = filePath,
                            folderPath = folderPath,
                            artworkUri = artworkUri,
                            artworkColorHex = pickPaletteColor(album.hashCode()),
                            lyrics = lrc,
                            replayGainTrackDb = rg.trackGainDb,
                            replayGainAlbumDb = rg.albumGainDb,
                            dateAddedSec = dateAdded,
                            isSampleTrack = false
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not yet granted
        } catch (_: Exception) {
            // Fallback gracefully
        }

        // Also scan any local audio files stored in the app's Music directory
        val appMusicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        if (appMusicDir != null && appMusicDir.exists()) {
            val supportedExt = setOf("mp3", "flac", "wav", "ogg", "opus", "m4a", "aac")
            appMusicDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in supportedExt }
                .forEach { file ->
                    val id = file.absolutePath.hashCode().toLong() and 0x7FFFFFFFL
                    if (tracks.none { it.id == id }) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(file.absolutePath)
                            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                                ?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                ?.takeIf { it.isNotBlank() }
                                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                                    ?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
                            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                                ?.takeIf { it.isNotBlank() } ?: "Local Music"
                            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                                ?.takeIf { it.isNotBlank() } ?: "Unknown"
                            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                                ?.take(4)?.toIntOrNull() ?: 2024
                            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull() ?: 180_000L
                            val artworkUri = AudioTagHelper.extractAndCacheArtwork(context, id, retriever)
                            val rg = AudioTagHelper.readReplayGain(file)
                            val lrc = AudioTagHelper.readSidecarLyrics(file)
                            val format = file.extension.uppercase()
                            tracks.add(
                                Track(
                                    id = id,
                                    title = title,
                                    artist = artist,
                                    album = album,
                                    genre = genre,
                                    year = year,
                                    durationMs = duration,
                                    bitrateKbps = if (format == "FLAC") 960 else 320,
                                    format = format,
                                    contentUri = Uri.fromFile(file).toString(),
                                    filePath = file.absolutePath,
                                    folderPath = file.parent ?: "MusicBee",
                                    artworkUri = artworkUri,
                                    artworkColorHex = pickPaletteColor(album.hashCode()),
                                    lyrics = lrc,
                                    replayGainTrackDb = rg.trackGainDb,
                                    replayGainAlbumDb = rg.albumGainDb,
                                    dateAddedSec = file.lastModified() / 1000L,
                                    isSampleTrack = false
                                )
                            )
                        } catch (_: Exception) {
                        } finally {
                            try {
                                retriever.release()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
        }

        tracks
    }

    private fun detectFormatFromMime(mime: String): String {
        val m = mime.lowercase()
        return when {
            m.contains("flac") -> "FLAC"
            m.contains("opus") -> "OPUS"
            m.contains("ogg") -> "OGG"
            m.contains("wav") -> "WAV"
            m.contains("aac") || m.contains("mp4") || m.contains("m4a") -> "AAC"
            else -> "MP3"
        }
    }

    private fun pickPaletteColor(seed: Int): Long {
        val colors = listOf(
            0xFF4A3110L,
            0xFF1E3A5FL,
            0xFF3E2247L,
            0xFF17443BL,
            0xFF522828L,
            0xFF2B3548L
        )
        return colors[(seed and 0x7FFFFFFF) % colors.size]
    }

    companion object {
        fun sampleShowcaseTracks(): List<Track> = listOf(
            Track(
                id = 1001L,
                title = "Golden Hour Resonance",
                artist = "Amber Hive Quartet",
                album = "Honeycomb Sessions",
                genre = "Electronic",
                year = 2025,
                trackNumber = 1,
                durationMs = 18_000L,
                bitrateKbps = 1042,
                format = "FLAC",
                contentUri = "asset:///demo/golden_hour.wav",
                artworkColorHex = 0xFF5C3A08L,
                rating = 5.0f,
                playCount = 42,
                isLoved = true,
                lyrics = "[00:12] Warm analog signals drifting through the night\n[00:26] Lossless frequencies glowing amber bright\n[00:40] Every harmonic aligned in stereo space\n[00:54] MusicBee mobile keeps the steady pace",
                dateAddedSec = 1_760_000_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1002L,
                title = "Midnight Analog Tape",
                artist = "Amber Hive Quartet",
                album = "Honeycomb Sessions",
                genre = "Electronic",
                year = 2025,
                trackNumber = 2,
                durationMs = 18_000L,
                bitrateKbps = 988,
                format = "FLAC",
                contentUri = "asset:///demo/midnight_tape.wav",
                artworkColorHex = 0xFF5C3A08L,
                rating = 4.5f,
                playCount = 29,
                isLoved = true,
                lyrics = "Soft hiss of magnetic tape spinning slow\nBasslines humming under studio glow",
                dateAddedSec = 1_759_900_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1003L,
                title = "Velvet Skyline",
                artist = "Sora Takahashi",
                album = "Neon Raindrops",
                genre = "Jazz",
                year = 2024,
                trackNumber = 1,
                durationMs = 18_000L,
                bitrateKbps = 320,
                format = "MP3",
                contentUri = "asset:///demo/velvet_skyline.wav",
                artworkColorHex = 0xFF1B365CL,
                rating = 4.5f,
                playCount = 34,
                isLoved = false,
                lyrics = "Instrumental jazz suite recorded live in Tokyo.",
                dateAddedSec = 1_759_800_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1004L,
                title = "Rain on Shinjuku Glass",
                artist = "Sora Takahashi",
                album = "Neon Raindrops",
                genre = "Jazz",
                year = 2024,
                trackNumber = 2,
                durationMs = 18_000L,
                bitrateKbps = 192,
                format = "OPUS",
                contentUri = "asset:///demo/shinjuku_rain.wav",
                artworkColorHex = 0xFF1B365CL,
                rating = 4.0f,
                playCount = 19,
                isLoved = false,
                dateAddedSec = 1_759_700_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1005L,
                title = "Cinder & Chrome",
                artist = "The Redline Collective",
                album = "Overdrive Telemetry",
                genre = "Rock",
                year = 2023,
                trackNumber = 3,
                durationMs = 18_000L,
                bitrateKbps = 1120,
                format = "FLAC",
                contentUri = "asset:///demo/cinder_chrome.wav",
                artworkColorHex = 0xFF542126L,
                rating = 5.0f,
                playCount = 51,
                isLoved = true,
                dateAddedSec = 1_759_600_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1006L,
                title = "Acoustic Driftwood",
                artist = "Clara Vance",
                album = "Northern Pines",
                genre = "Acoustic",
                year = 2024,
                trackNumber = 1,
                durationMs = 18_000L,
                bitrateKbps = 256,
                format = "AAC",
                contentUri = "asset:///demo/acoustic_driftwood.wav",
                artworkColorHex = 0xFF1A4738L,
                rating = 4.0f,
                playCount = 16,
                isLoved = false,
                dateAddedSec = 1_759_500_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1007L,
                title = "Nocturne in D Minor (Studio Master)",
                artist = "Elena Rostova",
                album = "Chamber Works",
                genre = "Classical",
                year = 2022,
                trackNumber = 4,
                durationMs = 18_000L,
                bitrateKbps = 1411,
                format = "WAV",
                contentUri = "asset:///demo/nocturne_dm.wav",
                artworkColorHex = 0xFF3A2347L,
                rating = 4.5f,
                playCount = 22,
                isLoved = true,
                dateAddedSec = 1_759_400_000L,
                isSampleTrack = true
            ),
            Track(
                id = 1008L,
                title = "Subharmonic Pulse",
                artist = "Kestrel Audio",
                album = "Deep Telemetry",
                genre = "Electronic",
                year = 2025,
                trackNumber = 1,
                durationMs = 18_000L,
                bitrateKbps = 950,
                format = "FLAC",
                contentUri = "asset:///demo/subharmonic_pulse.wav",
                artworkColorHex = 0xFF28344AL,
                rating = 3.5f,
                playCount = 11,
                isLoved = false,
                dateAddedSec = 1_759_300_000L,
                isSampleTrack = true
            )
        )

        fun defaultRadioStations(): List<RadioStation> = listOf(
            RadioStation(
                id = "radio_soma_groovesalad",
                name = "SomaFM Groove Salad",
                genre = "Ambient / Downtempo",
                bitrate = "128k AAC",
                streamUrl = "https://ice1.somafm.com/groovesalad-128-aac"
            ),
            RadioStation(
                id = "radio_soma_defcon",
                name = "SomaFM DEF CON Radio",
                genre = "Electronic / Synth",
                bitrate = "128k AAC",
                streamUrl = "https://ice1.somafm.com/defcon-128-aac"
            ),
            RadioStation(
                id = "radio_jazz24",
                name = "Jazz24 Live",
                genre = "Jazz",
                bitrate = "128k MP3",
                streamUrl = "https://live.wostreaming.net/direct/ppm-jazz24aac-ibc1"
            ),
            RadioStation(
                id = "radio_paradise",
                name = "Radio Paradise (Main Mix)",
                genre = "Eclectic / Rock / Indie",
                bitrate = "320k AAC",
                streamUrl = "https://stream.radioparadise.com/aac-320"
            )
        )
    }
}
