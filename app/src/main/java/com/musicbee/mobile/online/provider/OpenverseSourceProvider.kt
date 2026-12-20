package com.musicbee.mobile.online.provider

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder

/**
 * Keyless Openverse Audio API v1 provider (100% free, zero API key required).
 * Aggregates Creative Commons & Public Domain music from Jamendo & Wikimedia Commons
 * with exact CC license codes, attribution strings, and landing URLs.
 */
class OpenverseSourceProvider : MusicSourceProvider {

    override val source: TrackSource = TrackSource.OPENVERSE

    companion object {
        private const val BASE_URL = "https://api.openverse.org/v1/audio/"
    }

    private val client = OnlineHttpFactory.sharedClient
    private val gson = Gson()
    private val cache = TtlCache<List<UnifiedTrack>>(ttlMs = 6 * 60 * 60 * 1000L)

    override suspend fun fetchFeatured(filter: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val q = filter.ifBlank { "chill" }
        search(q)
    }

    override suspend fun search(query: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim().ifBlank { "chill" }
        val cacheKey = "ov:${trimmed.lowercase()}"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        // Anonymous Openverse requests allow max page_size=20 (higher values return HTTP 401)
        val url = "${BASE_URL}?q=${enc(trimmed)}&category=music&page_size=20"
        val req = Request.Builder().url(url).get().build()

        try {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    cache.getStale(cacheKey)?.let { return@withContext Result.success(it) }
                    return@withContext Result.failure(RuntimeException("Openverse rate limit reached (HTTP 429). Try Live Radio or Local Library."))
                }
                if (!resp.isSuccessful) {
                    cache.getStale(cacheKey)?.let { return@withContext Result.success(it) }
                    return@withContext Result.failure(RuntimeException("Openverse temporarily unavailable (HTTP ${resp.code})"))
                }
                val body = resp.body?.string().orEmpty()
                val tracks = parseTracks(body)
                cache.put(cacheKey, tracks)
                Result.success(tracks)
            }
        } catch (e: Exception) {
            cache.getStale(cacheKey)?.let { return@withContext Result.success(it) }
            Result.failure(RuntimeException(e.message ?: "Unable to reach Openverse"))
        }
    }

    override suspend fun resolveStreamUrl(track: UnifiedTrack): String {
        if (track.streamUrl.isNotBlank()) return track.streamUrl
        return try {
            val req = Request.Builder().url("${BASE_URL}${enc(track.sourceTrackId)}/").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return track.streamUrl
                val obj = gson.fromJson(resp.body?.string().orEmpty(), JsonObject::class.java)
                obj?.get("url")?.takeIf { !it.isJsonNull }?.asString ?: track.streamUrl
            }
        } catch (_: Exception) {
            track.streamUrl
        }
    }

    private fun parseTracks(json: String): List<UnifiedTrack> {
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
            // Skip tiny sound effects < 25s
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
}
