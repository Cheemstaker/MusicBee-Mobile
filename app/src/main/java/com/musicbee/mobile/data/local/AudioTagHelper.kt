package com.musicbee.mobile.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.musicbee.mobile.data.model.LrcLine
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

data class ReplayGainInfo(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null
)

/**
 * Extracts embedded album artwork (cached to disk), ReplayGain tags from FLAC/MP3 headers,
 * sidecar/embedded .lrc synchronized lyrics, and writes sidecar/tag updates.
 */
object AudioTagHelper {

    private val LRC_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun extractAndCacheArtwork(context: Context, trackId: Long, retriever: MediaMetadataRetriever): String? {
        val artDir = File(context.cacheDir, "artwork").apply { if (!exists()) mkdirs() }
        val artFile = File(artDir, "art_$trackId.jpg")
        if (artFile.exists() && artFile.length() > 0L) {
            return Uri.fromFile(artFile).toString()
        }
        val bytes = try {
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } ?: return null

        return try {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val scaled = if (bmp.width > 600 || bmp.height > 600) {
                val ratio = 600f / maxOf(bmp.width, bmp.height)
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * ratio).toInt().coerceAtLeast(1),
                    (bmp.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
            FileOutputStream(artFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            Uri.fromFile(artFile).toString()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Reads REPLAYGAIN_TRACK_GAIN / REPLAYGAIN_ALBUM_GAIN from FLAC Vorbis comments or MP3 ID3v2 headers.
     */
    fun readReplayGain(file: File): ReplayGainInfo {
        if (!file.exists() || !file.canRead()) return ReplayGainInfo()
        return try {
            val maxRead = minOf(file.length(), 256 * 1024L).toInt()
            val buf = ByteArray(maxRead)
            RandomAccessFile(file, "r").use { raf ->
                raf.readFully(buf)
            }
            val text = String(buf, Charsets.ISO_8859_1)
            val trackGain = parseGainValue(text, "REPLAYGAIN_TRACK_GAIN")
            val albumGain = parseGainValue(text, "REPLAYGAIN_ALBUM_GAIN")
            ReplayGainInfo(trackGainDb = trackGain, albumGainDb = albumGain)
        } catch (_: Exception) {
            ReplayGainInfo()
        }
    }

    private fun parseGainValue(headerText: String, key: String): Float? {
        val idx = headerText.indexOf(key, ignoreCase = true)
        if (idx < 0) return null
        val slice = headerText.substring(idx + key.length, (idx + key.length + 24).coerceAtMost(headerText.length))
        val match = Regex("""([+-]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE).find(slice)
            ?: Regex("""=\s*([+-]?\d+(?:\.\d+)?)""").find(slice)
        return match?.groupValues?.getOrNull(1)?.toFloatOrNull()?.coerceIn(-18f, 12f)
    }

    /**
     * Checks for a matching sidecar .lrc file next to the audio file (e.g. Song.flac -> Song.lrc).
     */
    fun readSidecarLyrics(audioFile: File): String {
        val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
        if (lrcFile.exists() && lrcFile.canRead()) {
            return try {
                lrcFile.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                ""
            }
        }
        return ""
    }

    /**
     * Writes updated lyrics to a sidecar .lrc/.txt file next to the audio file when writable.
     */
    fun writeSidecarLyricsIfPossible(audioFilePath: String, lyrics: String) {
        if (audioFilePath.isBlank() || lyrics.isBlank()) return
        try {
            val audioFile = File(audioFilePath)
            val parent = audioFile.parentFile ?: return
            if (parent.canWrite()) {
                val lrcFile = File(parent, "${audioFile.nameWithoutExtension}.lrc")
                lrcFile.writeText(lyrics, Charsets.UTF_8)
            }
        } catch (_: Exception) {
        }
    }

    fun parseLrcLines(rawLyrics: String): List<LrcLine> {
        if (rawLyrics.isBlank()) return emptyList()
        val parsed = mutableListOf<LrcLine>()
        rawLyrics.lineSequence().forEach { line ->
            val match = LRC_REGEX.find(line.trim())
            if (match != null) {
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = match.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val text = match.groupValues[4].trim()
                if (text.isNotEmpty()) {
                    parsed.add(LrcLine(timeMs = (min * 60_000L) + (sec * 1000L) + ms, text = text))
                }
            }
        }
        return parsed.sortedBy { it.timeMs }
    }
}
