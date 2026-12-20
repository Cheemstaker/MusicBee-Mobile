package com.musicbee.mobile.online.provider

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.InetAddress
import java.net.URLEncoder

/**
 * Keyless Radio Browser API provider (AGPL-3.0 open metadata mirror pool, zero API key, zero quota).
 * Resolves mirrors via all.api.radio-browser.info with automatic mirror rotation on 5xx / timeout.
 */
class RadioBrowserSourceProvider : MusicSourceProvider {

    override val source: TrackSource = TrackSource.RADIO_BROWSER

    private val client = OnlineHttpFactory.sharedClient
    private val gson = Gson()
    private val cache = TtlCache<List<UnifiedTrack>>(ttlMs = 30 * 60 * 1000L)

    private val fallbackMirrors = listOf(
        "de1.api.radio-browser.info",
        "fi1.api.radio-browser.info",
        "at1.api.radio-browser.info"
    )

    @Volatile
    var activeMirrorHost: String = fallbackMirrors.first()
        private set

    private var resolvedMirrors: List<String> = emptyList()

    private fun getMirrorPool(): List<String> {
        if (resolvedMirrors.isEmpty()) {
            resolvedMirrors = try {
                val hosts = InetAddress.getAllByName("all.api.radio-browser.info")
                    .mapNotNull { it.canonicalHostName?.takeIf { h -> h.contains("radio-browser.info") } }
                    .distinct()
                    .shuffled()
                if (hosts.isNotEmpty()) hosts + fallbackMirrors else fallbackMirrors
            } catch (_: Exception) {
                fallbackMirrors
            }.distinct()
        }
        return resolvedMirrors
    }

    override suspend fun fetchFeatured(filter: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val cacheKey = "radio:$filter"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        val path = when (filter.lowercase()) {
            "india" -> "/json/stations/search?countrycode=IN&order=clickcount&reverse=true&hidebroken=true&limit=40"
            "global top" -> "/json/stations/topclick/40?hidebroken=true"
            else -> "/json/stations/search?tag=${enc(filter.lowercase())}&order=clickcount&reverse=true&hidebroken=true&limit=40"
        }
        executeWithMirrorRotation(path, cacheKey)
    }

    override suspend fun search(query: String): Result<List<UnifiedTrack>> = search(query, "Global Top")

    suspend fun search(query: String, filter: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext fetchFeatured(filter.ifBlank { "India" })
        val normalizedFilter = filter.trim().lowercase()
        val cacheKey = "radio_search:${trimmed.lowercase()}:$normalizedFilter"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        val path = buildString {
            append("/json/stations/search?name=${enc(trimmed)}&order=clickcount&reverse=true&hidebroken=true&limit=40")
            when (normalizedFilter) {
                "india" -> append("&countrycode=IN")
                "", "global top" -> Unit
                else -> append("&tag=${enc(normalizedFilter)}")
            }
        }
        executeWithMirrorRotation(path, cacheKey)
    }

    override suspend fun resolveStreamUrl(track: UnifiedTrack): String {
        if (track.streamUrl.isNotBlank()) return track.streamUrl
        return try {
            val host = activeMirrorHost
            val url = "https://$host/json/stations/byuuid/${enc(track.sourceTrackId)}"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return track.streamUrl
                val arr = gson.fromJson(resp.body?.string().orEmpty(), JsonArray::class.java)
                val first = arr?.firstOrNull()?.asJsonObject
                first?.get("url_resolved")?.asString?.takeIf { it.isNotBlank() } ?: track.streamUrl
            }
        } catch (_: Exception) {
            track.streamUrl
        }
    }

    private fun executeWithMirrorRotation(path: String, cacheKey: String): Result<List<UnifiedTrack>> {
        val mirrors = getMirrorPool()
        var lastError = "Unable to reach Radio Browser mirrors"

        for (mirror in mirrors) {
            val url = "https://$mirror$path"
            val req = Request.Builder().url(url).get().build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val stations = parseStations(body)
                        activeMirrorHost = mirror
                        cache.put(cacheKey, stations)
                        return Result.success(stations)
                    } else {
                        lastError = "Mirror $mirror returned HTTP ${resp.code}"
                    }
                }
            } catch (e: Exception) {
                lastError = e.message ?: "Mirror $mirror unreachable"
            }
        }

        cache.getStale(cacheKey)?.let { return Result.success(it) }
        return Result.failure(RuntimeException(lastError))
    }

    private fun parseStations(json: String): List<UnifiedTrack> {
        val arr = gson.fromJson(json, JsonArray::class.java) ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.asJsonObject
            val uuid = obj.get("stationuuid")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
            val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val streamUrl = obj.get("url_resolved")?.takeIf { !it.isJsonNull }?.asString?.trim()
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@mapNotNull null

            val country = obj.get("country")?.takeIf { !it.isJsonNull }?.asString ?: "Global"
            val codec = obj.get("codec")?.takeIf { !it.isJsonNull }?.asString?.uppercase()?.ifBlank { "STREAM" } ?: "STREAM"
            val bitrate = obj.get("bitrate")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val tags = obj.get("tags")?.takeIf { !it.isJsonNull }?.asString
                ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.take(2)?.joinToString(" • ")
                ?.ifBlank { "Live Radio" } ?: "Live Radio"
            val favicon = obj.get("favicon")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.startsWith("http") }
            val homepage = obj.get("homepage")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.startsWith("http") }
                ?: "https://www.radio-browser.info/history/$uuid"
            val isHls = (obj.get("hls")?.takeIf { !it.isJsonNull }?.asInt ?: 0) == 1

            UnifiedTrack(
                source = TrackSource.RADIO_BROWSER,
                sourceTrackId = uuid,
                title = name,
                artist = "$country • $tags",
                album = "Radio Browser Live",
                genre = tags,
                durationMs = 0L,
                artworkUrl = favicon,
                streamUrl = streamUrl,
                format = if (isHls) "HLS" else codec,
                bitrateKbps = bitrate,
                country = country,
                isLiveStream = true,
                license = LicenseInfo(
                    providerName = "Radio Browser",
                    licenseType = "Public Live Broadcast (AGPL-3.0 metadata)",
                    attributionText = "$name ($country) — discovered via Radio Browser open directory",
                    sourceUrl = homepage,
                    isDownloadable = false
                )
            )
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
