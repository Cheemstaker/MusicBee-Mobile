package com.musicbee.mobile.online.provider

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder

/**
 * Keyless Creative Commons & Public Domain music provider (100% free, zero API key required).
 * Primary: Openverse Audio API v1 (Jamendo + Wikimedia Commons, max page_size=20 anonymous).
 * Automatic Fallback: Internet Archive (archive.org netlabels & opensource_audio) — unlimited,
 * keyless CC/PD catalog used automatically whenever Openverse hits its 10/day anonymous search cap
 * or is temporarily unavailable.
 */
class OpenverseSourceProvider : MusicSourceProvider {

    override val source: TrackSource = TrackSource.OPENVERSE

    companion object {
        private const val OPENVERSE_BASE_URL = "https://api.openverse.org/v1/audio/"
        private const val ARCHIVE_SEARCH_URL = "https://archive.org/advancedsearch.php"
        private const val ARCHIVE_META_URL = "https://archive.org/metadata/"
    }

    private val client = OnlineHttpFactory.sharedClient
    private val gson = Gson()
    private val cache = TtlCache<List<UnifiedTrack>>(ttlMs = 6 * 60 * 60 * 1000L)

    @Volatile
    private var openverseCooldownUntilMs: Long = 0L

    override suspend fun fetchFeatured(filter: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val q = if (filter.isBlank() || filter.equals("All", ignoreCase = true)) "music" else filter
        search(q)
    }

    suspend fun search(query: String, category: String): Result<List<UnifiedTrack>> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return fetchFeatured(category)
        val useCat = category.isNotBlank() && !category.equals("All", ignoreCase = true)
        val combined = if (useCat && !trimmed.contains(category, ignoreCase = true)) "$trimmed $category" else trimmed
        return search(combined)
    }

    override suspend fun search(query: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim().ifBlank { "chill" }
        val cacheKey = "cc:${trimmed.lowercase()}"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        // 1) Try Openverse first if not currently in anonymous rate-limit cooldown
        val now = System.currentTimeMillis()
        if (now >= openverseCooldownUntilMs) {
            val openverseResult = fetchFromOpenverse(trimmed)
            if (openverseResult != null && openverseResult.isNotEmpty()) {
                cache.put(cacheKey, openverseResult)
                return@withContext Result.success(openverseResult)
            }
        }

        // 2) Seamless fallback to Internet Archive (unlimited keyless CC/PD music)
        val archiveResult = fetchFromInternetArchive(trimmed)
        if (archiveResult.isNotEmpty()) {
            cache.put(cacheKey, archiveResult)
            return@withContext Result.success(archiveResult)
        }

        cache.getStale(cacheKey)?.let { return@withContext Result.success(it) }
        Result.failure(RuntimeException("No free CC tracks found for \"$trimmed\". Try another genre or Live Radio."))
    }

    override suspend fun resolveStreamUrl(track: UnifiedTrack): String {
        if (track.streamUrl.isNotBlank()) return track.streamUrl
        return try {
            val req = Request.Builder().url("${OPENVERSE_BASE_URL}${enc(track.sourceTrackId)}/").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return track.streamUrl
                val obj = gson.fromJson(resp.body?.string().orEmpty(), JsonObject::class.java)
                obj?.get("url")?.takeIf { !it.isJsonNull }?.asString ?: track.streamUrl
            }
        } catch (_: Exception) {
            track.streamUrl
        }
    }

    private fun fetchFromOpenverse(query: String): List<UnifiedTrack>? {
        // Anonymous Openverse requests allow max page_size=20 (higher values return HTTP 401)
        val url = "${OPENVERSE_BASE_URL}?q=${enc(query)}&category=music&page_size=20"
        val req = Request.Builder().url(url).get().build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 429 || resp.code == 401 || resp.code == 403) {
                    // Openverse enforces 10/day anonymous search cap; cool down and use Internet Archive
                    openverseCooldownUntilMs = System.currentTimeMillis() + (6 * 60 * 60 * 1000L)
                    return null
                }
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                parseOpenverseTracks(body).takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchFromInternetArchive(query: String): List<UnifiedTrack> {
        val safeQuery = query.replace(Regex("[^a-zA-Z0-9\\s\\-]"), " ").trim().ifBlank { "chill" }
        val solrQuery = "mediatype:audio AND (collection:netlabels OR collection:opensource_audio) AND ($safeQuery)"
        val url = "${ARCHIVE_SEARCH_URL}?q=${enc(solrQuery)}" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl" +
            "&sort[]=downloads+desc&rows=16&page=1&output=json"
        val req = Request.Builder().url(url).get().build()

        val docs = try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = gson.fromJson(resp.body?.string().orEmpty(), JsonObject::class.java)
                val response = root?.getAsJsonObject("response")
                response?.getAsJsonArray("docs")?.map { it.asJsonObject } ?: emptyList()
            }
        } catch (_: Exception) {
            return emptyList()
        }

        if (docs.isEmpty()) return emptyList()

        // Resolve direct playable MP3/OGG stream URLs & durations in parallel
        return coroutineScope {
            docs.take(14).map { doc ->
                async(Dispatchers.IO) { resolveArchiveDoc(doc, query) }
            }.awaitAll().filterNotNull()
        }
    }

    private fun resolveArchiveDoc(doc: JsonObject, queryLabel: String): UnifiedTrack? {
        val identifier = doc.get("identifier")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null
        val releaseTitle = firstString(doc.get("title"))?.trim()?.takeIf { it.isNotBlank() } ?: identifier
        val creator = firstString(doc.get("creator"))?.trim()?.takeIf { it.isNotBlank() } ?: "Netlabel Artist"
        val licenseUrl = firstString(doc.get("licenseurl"))?.trim().orEmpty()

        val metaUrl = "${ARCHIVE_META_URL}${encPath(identifier)}/files"
        val req = Request.Builder().url(metaUrl).get().build()

        val pickedFile = try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = gson.fromJson(resp.body?.string().orEmpty(), JsonObject::class.java)
                val files = root?.getAsJsonArray("result") ?: return null
                pickBestAudioFile(files.map { it.asJsonObject })
            }
        } catch (_: Exception) {
            return null
        } ?: return null

        val fileName = pickedFile.get("name")?.takeIf { !it.isJsonNull }?.asString ?: return null
        val trackTitle = pickedFile.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?.takeIf { it.isNotBlank() } ?: releaseTitle
        val trackArtist = pickedFile.get("creator")?.takeIf { !it.isJsonNull }?.asString?.trim()
            ?.takeIf { it.isNotBlank() } ?: creator
        val durationMs = parseArchiveDurationMs(pickedFile.get("length")?.takeIf { !it.isJsonNull }?.asString)
        val ext = fileName.substringAfterLast('.', "mp3").uppercase()
        val bitrate = pickedFile.get("bitrate")?.takeIf { !it.isJsonNull }?.asString?.toIntOrNull() ?: 192

        val streamUrl = "https://archive.org/download/${encPath(identifier)}/${encPath(fileName)}"
        val artworkUrl = "https://archive.org/services/img/${encPath(identifier)}"
        val detailsUrl = "https://archive.org/details/${encPath(identifier)}"
        val licenseLabel = formatArchiveLicense(licenseUrl)

        return UnifiedTrack(
            source = TrackSource.OPENVERSE,
            sourceTrackId = "ia:$identifier",
            title = trackTitle,
            artist = trackArtist,
            album = releaseTitle,
            genre = queryLabel.replaceFirstChar { it.uppercase() },
            durationMs = durationMs,
            artworkUrl = artworkUrl,
            streamUrl = streamUrl,
            format = ext,
            bitrateKbps = bitrate,
            isLiveStream = false,
            license = LicenseInfo(
                providerName = "Internet Archive",
                licenseType = licenseLabel,
                attributionText = "\"$trackTitle\" by $trackArtist — $licenseLabel via Internet Archive",
                sourceUrl = detailsUrl,
                isDownloadable = false
            )
        )
    }

    private fun pickBestAudioFile(files: List<JsonObject>): JsonObject? {
        val candidates = files.filter { f ->
            val name = f.get("name")?.takeIf { !it.isJsonNull }?.asString?.lowercase() ?: return@filter false
            val isAudio = name.endsWith(".mp3") || name.endsWith(".ogg") || name.endsWith(".flac")
            if (!isAudio) return@filter false
            val durMs = parseArchiveDurationMs(f.get("length")?.takeIf { !it.isJsonNull }?.asString, defaultMs = 180_000L)
            durMs >= 30_000L
        }
        if (candidates.isEmpty()) return null

        // Prefer standard VBR/CBR MP3 (best Android ExoPlayer compatibility & low bandwidth), skip 64kbps if higher exists
        return candidates.firstOrNull {
            val n = it.get("name")?.asString?.lowercase().orEmpty()
            n.endsWith(".mp3") && !n.contains("_64kb") && !n.contains("_vbr_mp3")
        } ?: candidates.firstOrNull {
            it.get("name")?.asString?.lowercase()?.endsWith(".mp3") == true
        } ?: candidates.firstOrNull {
            it.get("name")?.asString?.lowercase()?.endsWith(".ogg") == true
        } ?: candidates.firstOrNull()
    }

    private fun parseArchiveDurationMs(raw: String?, defaultMs: Long = 180_000L): Long {
        if (raw.isNullOrBlank()) return defaultMs
        val trimmed = raw.trim()
        trimmed.toDoubleOrNull()?.let { sec ->
            return (sec * 1000.0).toLong().coerceAtLeast(30_000L)
        }
        val parts = trimmed.split(":").mapNotNull { it.toLongOrNull() }
        val sec = when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> return defaultMs
        }
        return (sec * 1000L).coerceAtLeast(30_000L)
    }

    private fun formatArchiveLicense(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains("publicdomain") || lower.contains("/zero/") -> "Public Domain / CC0"
            lower.contains("creativecommons.org/licenses/") -> {
                val segs = lower.substringAfter("creativecommons.org/licenses/").split("/").filter { it.isNotBlank() }
                val code = segs.getOrNull(0)?.uppercase() ?: "CC"
                val ver = segs.getOrNull(1) ?: ""
                "CC $code $ver".trim()
            }
            else -> "Creative Commons / Open Audio"
        }
    }

    private fun firstString(el: JsonElement?): String? {
        if (el == null || el.isJsonNull) return null
        return when {
            el.isJsonPrimitive -> el.asString
            el.isJsonArray -> el.asJsonArray.firstOrNull()?.takeIf { !it.isJsonNull }?.asString
            else -> null
        }
    }

    private fun parseOpenverseTracks(json: String): List<UnifiedTrack> {
        val root = gson.fromJson(json, JsonObject::class.java) ?: return emptyList()
        val results = root.getAsJsonArray("results") ?: return emptyList()

        return results.mapNotNull { el ->
            val obj = el.asJsonObject
            val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val audioUrl = obj.get("url")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@mapNotNull null

            val creator = obj.get("creator")?.takeIf { !it.isJsonNull }?.asString?.trim()?.ifBlank { "CC Artist" } ?: "CC Artist"
            val provider = obj.get("provider")?.takeIf { !it.isJsonNull }?.asString?.replaceFirstChar { it.uppercase() } ?: "Openverse"
            val durationMs = obj.get("duration")?.takeIf { !it.isJsonNull }?.asLong ?: 180_000L
            if (durationMs in 1L..24_999L) return@mapNotNull null

            val bitRateRaw = obj.get("bit_rate")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val bitrateKbps = if (bitRateRaw > 1000) bitRateRaw / 1000 else bitRateRaw
            val formatRaw = obj.get("filetype")?.takeIf { !it.isJsonNull }?.asString?.uppercase()?.ifBlank { "MP3" } ?: "MP3"
            val format = if (formatRaw.startsWith("MP3")) "MP3" else formatRaw
            val albumTitle = obj.getAsJsonObject("audio_set")
                ?.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
                ?: "Openverse ($provider)"
            val thumb = obj.get("thumbnail")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.startsWith("http") }
            val licCode = obj.get("license")?.takeIf { !it.isJsonNull }?.asString?.uppercase() ?: "CC"
            val licVer = obj.get("license_version")?.takeIf { !it.isJsonNull }?.asString ?: ""
            val attribution = obj.get("attribution")?.takeIf { !it.isJsonNull }?.asString
                ?: "$title by $creator ($licCode $licVer via $provider)"
            val landingUrl = obj.get("foreign_landing_url")?.takeIf { !it.isJsonNull }?.asString
                ?: obj.get("license_url")?.takeIf { !it.isJsonNull }?.asString
                ?: "https://openverse.org"

            UnifiedTrack(
                source = TrackSource.OPENVERSE,
                sourceTrackId = id,
                title = title,
                artist = creator,
                album = albumTitle,
                genre = "Creative Commons",
                durationMs = durationMs.coerceAtLeast(30_000L),
                artworkUrl = thumb,
                streamUrl = audioUrl,
                format = format,
                bitrateKbps = bitrateKbps,
                isLiveStream = false,
                license = LicenseInfo(
                    providerName = "Openverse ($provider)",
                    licenseType = "CC $licCode $licVer".trim(),
                    attributionText = attribution,
                    sourceUrl = landingUrl,
                    isDownloadable = false
                )
            )
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun encPath(v: String): String =
        v.split("/").joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
}
