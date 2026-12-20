package com.musicbee.mobile.online.provider

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.musicbee.mobile.BuildConfig
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder

/**
 * Audius REST API v1 provider (100% free plan, 500,000 req/month, direct CDN streaming).
 * Reads AUDIUS_API_KEY from BuildConfig (local.properties) or optional user-supplied key in prefs.
 */
class AudiusSourceProvider(context: Context) : MusicSourceProvider {

    override val source: TrackSource = TrackSource.AUDIUS

    companion object {
        private const val BASE_URL = "https://api.audius.co/v1"
        private const val APP_NAME = "MusicBeeMobile"
    }

    private val prefs = context.getSharedPreferences("musicbee_audius_prefs", Context.MODE_PRIVATE)
    private val client = OnlineHttpFactory.sharedClient
    private val gson = Gson()
    private val cache = TtlCache<List<UnifiedTrack>>(ttlMs = 20 * 60 * 1000L)

    @Volatile
    private var rateLimitedUntilMs: Long = 0L

    fun activeApiKey(): String {
        val custom = prefs.getString("custom_audius_api_key", "")?.trim().orEmpty()
        if (custom.isNotBlank()) return custom
        return BuildConfig.AUDIUS_API_KEY.trim()
    }

    fun hasApiKey(): Boolean = activeApiKey().isNotBlank()

    fun saveCustomApiKey(key: String) {
        prefs.edit().putString("custom_audius_api_key", key.trim()).apply()
    }

    override suspend fun fetchFeatured(filter: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val cacheKey = "trending:$filter"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        val url = buildString {
            append("$BASE_URL/tracks/trending?app_name=$APP_NAME&time=week&limit=30")
            if (filter.isNotBlank() && !filter.equals("Trending", ignoreCase = true)) {
                append("&genre=${enc(filter)}")
            }
        }
        executeTrackQuery(url, cacheKey)
    }

    override suspend fun search(query: String): Result<List<UnifiedTrack>> = search(query, "Trending")

    suspend fun search(query: String, genre: String): Result<List<UnifiedTrack>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext fetchFeatured(genre.ifBlank { "Trending" })
        val useGenre = genre.isNotBlank() && !genre.equals("Trending", ignoreCase = true)
        val cacheKey = "search:${trimmed.lowercase()}:${if (useGenre) genre.lowercase() else "all"}"
        cache.get(cacheKey)?.let { return@withContext Result.success(it) }

        val url = buildString {
            append("$BASE_URL/tracks/search?app_name=$APP_NAME&query=${enc(trimmed)}&limit=30")
            if (useGenre) {
                append("&genre=${enc(genre)}")
            }
        }
        executeTrackQuery(url, cacheKey)
    }

    override suspend fun resolveStreamUrl(track: UnifiedTrack): String {
        val key = activeApiKey()
        return buildString {
            append("$BASE_URL/tracks/${enc(track.sourceTrackId)}/stream?app_name=$APP_NAME")
            if (key.isNotBlank()) {
                append("&api_key=${enc(key)}")
            }
        }
    }

    private fun executeTrackQuery(url: String, cacheKey: String): Result<List<UnifiedTrack>> {
        val now = System.currentTimeMillis()
        if (now < rateLimitedUntilMs) {
            cache.getStale(cacheKey)?.let { return Result.success(it) }
            val waitSec = ((rateLimitedUntilMs - now) / 1000L).coerceAtLeast(1L)
            return Result.failure(RuntimeException("Audius rate limit active (retry in ${waitSec}s). Try Live Radio or Local Library."))
        }

        val reqBuilder = Request.Builder().url(url).get()
        val key = activeApiKey()
        if (key.isNotBlank()) {
            reqBuilder.header("x-api-key", key)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 60L
                    rateLimitedUntilMs = System.currentTimeMillis() + (retryAfter * 1000L)
                    cache.getStale(cacheKey)?.let { return Result.success(it) }
                    return Result.failure(RuntimeException("Audius quota reached (HTTP 429). Serving Live Radio & Local Audio."))
                }
                if (resp.code == 401 || resp.code == 403) {
                    return Result.failure(
                        RuntimeException("Audius API key required or invalid (HTTP ${resp.code}). Add your free key in AUDIUS_API_KEY or tap Key.")
                    )
                }
                if (!resp.isSuccessful) {
                    cache.getStale(cacheKey)?.let { return Result.success(it) }
                    return Result.failure(RuntimeException("Audius temporarily unavailable (HTTP ${resp.code})"))
                }

                val body = resp.body?.string().orEmpty()
                val tracks = parseTracks(body)
                cache.put(cacheKey, tracks)
                Result.success(tracks)
            }
        } catch (e: Exception) {
            cache.getStale(cacheKey)?.let { return Result.success(it) }
            Result.failure(RuntimeException(e.message ?: "Unable to reach Audius"))
        }
    }

    private fun parseTracks(json: String): List<UnifiedTrack> {
        val root = gson.fromJson(json, JsonObject::class.java) ?: return emptyList()
        val data = root.getAsJsonArray("data") ?: return emptyList()
        val key = activeApiKey()

        return data.mapNotNull { el ->
            val obj = el.asJsonObject
            val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
            val isStreamable = obj.get("is_streamable")?.takeIf { !it.isJsonNull }?.asBoolean ?: true
            if (!isStreamable) return@mapNotNull null

            val userObj = obj.getAsJsonObject("user")
            val artist = userObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "Audius Artist"
            val genre = obj.get("genre")?.takeIf { !it.isJsonNull }?.asString ?: "Indie"
            val durationSec = obj.get("duration")?.takeIf { !it.isJsonNull }?.asLong ?: 180L
            val permalink = obj.get("permalink")?.takeIf { !it.isJsonNull }?.asString ?: ""
            val isDownloadable = obj.get("is_downloadable")?.takeIf { !it.isJsonNull }?.asBoolean ?: false

            val artworkObj = obj.getAsJsonObject("artwork")
            val artUrl = artworkObj?.get("480x480")?.takeIf { !it.isJsonNull }?.asString
                ?: artworkObj?.get("150x150")?.takeIf { !it.isJsonNull }?.asString

            val streamUrl = buildString {
                append("$BASE_URL/tracks/${enc(id)}/stream?app_name=$APP_NAME")
                if (key.isNotBlank()) append("&api_key=${enc(key)}")
            }

            val sourceUrl = if (permalink.startsWith("/")) "https://audius.co$permalink" else "https://audius.co"

            UnifiedTrack(
                source = TrackSource.AUDIUS,
                sourceTrackId = id,
                title = title,
                artist = artist,
                album = "Audius • $genre",
                genre = genre,
                durationMs = (durationSec * 1000L).coerceAtLeast(1000L),
                artworkUrl = artUrl,
                streamUrl = streamUrl,
                format = "MP3",
                bitrateKbps = 320,
                isLiveStream = false,
                license = LicenseInfo(
                    providerName = "Audius",
                    licenseType = "Artist-retained / Creative Commons",
                    attributionText = "$title by $artist — streamed directly via Audius",
                    sourceUrl = sourceUrl,
                    isDownloadable = isDownloadable
                )
            )
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
