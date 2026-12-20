package com.musicbee.mobile.online.provider

import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

interface MusicSourceProvider {
    val source: TrackSource
    suspend fun fetchFeatured(filter: String): Result<List<UnifiedTrack>>
    suspend fun search(query: String): Result<List<UnifiedTrack>>
    suspend fun resolveStreamUrl(track: UnifiedTrack): String
}

object OnlineHttpFactory {
    const val USER_AGENT = "MusicBee-Mobile/1.0 (Android; Open-Source)"

    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
                chain.proceed(req)
            }
            .build()
    }
}

class TtlCache<T>(private val ttlMs: Long = 20 * 60 * 1000L) {
    private data class Entry<T>(val value: T, val expiresAtMs: Long)
    private val map = ConcurrentHashMap<String, Entry<T>>()

    fun get(key: String): T? {
        val entry = map[key] ?: return null
        return if (System.currentTimeMillis() < entry.expiresAtMs) entry.value else null
    }

    fun getStale(key: String): T? = map[key]?.value

    fun put(key: String, value: T) {
        map[key] = Entry(value, System.currentTimeMillis() + ttlMs)
    }
}
