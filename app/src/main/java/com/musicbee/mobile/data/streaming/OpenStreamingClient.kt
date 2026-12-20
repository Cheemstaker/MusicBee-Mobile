package com.musicbee.mobile.data.streaming

import android.content.Context
import android.util.Xml
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.musicbee.mobile.data.model.OpenServerState
import com.musicbee.mobile.data.model.OpenServerType
import com.musicbee.mobile.data.model.PodcastEpisode
import com.musicbee.mobile.data.model.PodcastFeed
import com.musicbee.mobile.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * Open Streaming Client (100% free, zero DRM, native ExoPlayer playback):
 * - Subsonic / OpenSubsonic / Navidrome REST API (v1.16.1)
 * - Jellyfin REST API
 * - RSS / Atom Podcast Feed Parser
 */
class OpenStreamingClient(context: Context) {

    private val prefs = context.getSharedPreferences("musicbee_open_streaming", Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _serverState = MutableStateFlow(loadSavedServerState())
    val serverState: StateFlow<OpenServerState> = _serverState.asStateFlow()

    private val _podcastFeeds = MutableStateFlow(defaultFeeds())
    val podcastFeeds: StateFlow<List<PodcastFeed>> = _podcastFeeds.asStateFlow()

    private val _podcastEpisodes = MutableStateFlow<List<PodcastEpisode>>(emptyList())
    val podcastEpisodes: StateFlow<List<PodcastEpisode>> = _podcastEpisodes.asStateFlow()

    private val _isLoadingPodcasts = MutableStateFlow(false)
    val isLoadingPodcasts: StateFlow<Boolean> = _isLoadingPodcasts.asStateFlow()

    private fun loadSavedServerState(): OpenServerState {
        val typeName = prefs.getString("server_type", OpenServerType.SUBSONIC.name)
        val type = OpenServerType.entries.find { it.name == typeName } ?: OpenServerType.SUBSONIC
        val url = prefs.getString("server_url", "") ?: ""
        val user = prefs.getString("username", "") ?: ""
        return OpenServerState(
            serverType = type,
            serverUrl = url,
            username = user,
            statusMessage = if (url.isNotBlank()) "Saved server: $url" else "Connect a Navidrome, Subsonic, or Jellyfin server"
        )
    }

    suspend fun connectOpenServer(
        type: OpenServerType,
        rawUrl: String,
        username: String,
        password: String
    ) = withContext(Dispatchers.IO) {
        val baseUrl = rawUrl.trim().trimEnd('/')
        if (baseUrl.isBlank() || username.isBlank()) {
            _serverState.update { it.copy(statusMessage = "Please enter server URL and username") }
            return@withContext
        }

        _serverState.update {
            it.copy(
                serverType = type,
                serverUrl = baseUrl,
                username = username.trim(),
                isLoading = true,
                statusMessage = "Connecting to $baseUrl..."
            )
        }

        try {
            val tracks = when (type) {
                OpenServerType.SUBSONIC -> fetchSubsonicTracks(baseUrl, username.trim(), password)
                OpenServerType.JELLYFIN -> fetchJellyfinTracks(baseUrl, username.trim(), password)
            }
            prefs.edit()
                .putString("server_type", type.name)
                .putString("server_url", baseUrl)
                .putString("username", username.trim())
                .apply()

            _serverState.update {
                it.copy(
                    isConnected = true,
                    isLoading = false,
                    tracks = tracks,
                    statusMessage = "Connected (${type.label}) • ${tracks.size} tracks loaded"
                )
            }
        } catch (e: Exception) {
            _serverState.update {
                it.copy(
                    isConnected = false,
                    isLoading = false,
                    statusMessage = "Connection failed: ${e.message ?: "Unable to reach server"}"
                )
            }
        }
    }

    fun disconnectServer() {
        _serverState.update {
            it.copy(
                isConnected = false,
                tracks = emptyList(),
                statusMessage = "Disconnected from server"
            )
        }
    }

    private fun fetchSubsonicTracks(baseUrl: String, username: String, password: String): List<Track> {
        val salt = UUID.randomUUID().toString().replace("-", "").take(10)
        val token = md5Hex(password + salt)
        val authParams = "u=${enc(username)}&t=$token&s=$salt&v=1.16.1&c=MusicBeeMobile&f=json"

        val body = httpGet("$baseUrl/rest/getRandomSongs?$authParams&size=60")
        val root = gson.fromJson(body, JsonObject::class.java)
        val subsonic = root.getAsJsonObject("subsonic-response")
            ?: throw RuntimeException("Invalid Subsonic response")
        if (subsonic.get("status")?.asString != "ok") {
            val err = subsonic.getAsJsonObject("error")?.get("message")?.asString ?: "Authentication failed"
            throw RuntimeException(err)
        }

        val songs = subsonic.getAsJsonObject("randomSongs")?.getAsJsonArray("song") ?: return emptyList()
        return songs.mapNotNull { el ->
            val obj = el.asJsonObject
            val idStr = obj.get("id")?.asString ?: return@mapNotNull null
            val coverId = obj.get("coverArt")?.asString
            val streamUrl = "$baseUrl/rest/stream?$authParams&id=${enc(idStr)}"
            val artUrl = coverId?.let { "$baseUrl/rest/getCoverArt?$authParams&id=${enc(it)}&size=500" }
            val format = obj.get("suffix")?.asString?.uppercase() ?: "STREAM"

            Track(
                id = (idStr.hashCode().toLong() and 0x7FFFFFFFL) + 10_000_000L,
                title = obj.get("title")?.asString ?: "Unknown Track",
                artist = obj.get("artist")?.asString ?: "Unknown Artist",
                album = obj.get("album")?.asString ?: "Subsonic Library",
                genre = obj.get("genre")?.asString ?: "Stream",
                year = obj.get("year")?.asInt ?: 2024,
                durationMs = (obj.get("duration")?.asLong ?: 180L) * 1000L,
                bitrateKbps = obj.get("bitRate")?.asInt ?: 320,
                format = format,
                contentUri = streamUrl,
                artworkUri = artUrl,
                isSampleTrack = false
            )
        }
    }

    private fun fetchJellyfinTracks(baseUrl: String, username: String, password: String): List<Track> {
        val authHeader = "MediaBrowser Client=\"MusicBeeMobile\", Device=\"Android\", DeviceId=\"musicbee-android\", Version=\"1.0.0\""
        val authJson = gson.toJson(mapOf("Username" to username, "Pw" to password))
        val loginBody = httpPostJson(
            "$baseUrl/Users/AuthenticateByName",
            authJson,
            mapOf("X-Emby-Authorization" to authHeader)
        )
        val loginObj = gson.fromJson(loginBody, JsonObject::class.java)
        val accessToken = loginObj.get("AccessToken")?.asString
            ?: throw RuntimeException("Jellyfin login failed")
        val userId = loginObj.getAsJsonObject("User")?.get("Id")?.asString
            ?: throw RuntimeException("Missing Jellyfin User ID")

        val itemsBody = httpGet(
            "$baseUrl/Users/$userId/Items?IncludeItemTypes=Audio&Recursive=true&Limit=60&SortBy=DateCreated&SortOrder=Descending",
            mapOf("X-Emby-Token" to accessToken)
        )
        val itemsRoot = gson.fromJson(itemsBody, JsonObject::class.java)
        val items = itemsRoot.getAsJsonArray("Items") ?: return emptyList()

        return items.mapNotNull { el ->
            val obj = el.asJsonObject
            val idStr = obj.get("Id")?.asString ?: return@mapNotNull null
            val artistsArr = obj.getAsJsonArray("Artists")
            val artist = if (artistsArr != null && artistsArr.size() > 0) artistsArr[0].asString else "Unknown Artist"
            val runTimeTicks = obj.get("RunTimeTicks")?.asLong ?: 1_800_000_000L
            val durationMs = (runTimeTicks / 10_000L).coerceAtLeast(1000L)
            val streamUrl = "$baseUrl/Audio/$idStr/universal?UserId=$userId&DeviceId=musicbee-android&api_key=$accessToken&Container=opus,mp3,aac,m4a,flac,wav"
            val artUrl = "$baseUrl/Items/$idStr/Images/Primary?maxWidth=500&api_key=$accessToken"

            Track(
                id = (idStr.hashCode().toLong() and 0x7FFFFFFFL) + 20_000_000L,
                title = obj.get("Name")?.asString ?: "Unknown Track",
                artist = artist,
                album = obj.get("Album")?.asString ?: "Jellyfin Library",
                genre = "Jellyfin",
                year = obj.get("ProductionYear")?.asInt ?: 2024,
                durationMs = durationMs,
                bitrateKbps = 320,
                format = "STREAM",
                contentUri = streamUrl,
                artworkUri = artUrl,
                isSampleTrack = false
            )
        }
    }

    // ---- RSS Podcasts ----

    suspend fun loadPodcastFeed(feedUrl: String) = withContext(Dispatchers.IO) {
        val cleanUrl = feedUrl.trim()
        if (cleanUrl.isBlank()) return@withContext
        _isLoadingPodcasts.value = true
        try {
            val xml = httpGet(cleanUrl)
            val (feedTitle, feedArt, episodes) = parseRssXml(xml)
            val feed = PodcastFeed(url = cleanUrl, title = feedTitle, artworkUrl = feedArt)
            _podcastFeeds.update { current ->
                if (current.any { it.url == cleanUrl }) current else listOf(feed) + current
            }
            _podcastEpisodes.value = episodes
        } catch (_: Exception) {
        } finally {
            _isLoadingPodcasts.value = false
        }
    }

    private fun parseRssXml(xml: String): Triple<String, String?, List<PodcastEpisode>> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var channelTitle = "Podcast"
        var channelArt: String? = null
        val episodes = mutableListOf<PodcastEpisode>()

        var inItem = false
        var itemTitle = ""
        var itemAudio = ""
        var itemPubDate = ""
        var itemDurationMs = 1800_000L
        var itemArt: String? = null
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && episodes.size < 30) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.lowercase()
                    if (currentTag == "item") {
                        inItem = true
                        itemTitle = ""
                        itemAudio = ""
                        itemPubDate = ""
                        itemDurationMs = 1800_000L
                        itemArt = null
                    } else if (currentTag == "enclosure" && inItem) {
                        val url = parser.getAttributeValue(null, "url") ?: ""
                        if (url.isNotBlank()) itemAudio = url
                    } else if (currentTag == "itunes:image") {
                        val href = parser.getAttributeValue(null, "href")
                        if (!href.isNullOrBlank()) {
                            if (inItem) itemArt = href else if (channelArt == null) channelArt = href
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        if (!inItem && currentTag == "title" && channelTitle == "Podcast") {
                            channelTitle = text
                        } else if (inItem) {
                            when (currentTag) {
                                "title" -> if (itemTitle.isBlank()) itemTitle = text
                                "pubdate" -> if (itemPubDate.isBlank()) itemPubDate = text.take(16)
                                "itunes:duration" -> itemDurationMs = parsePodcastDuration(text)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true) && inItem) {
                        if (itemTitle.isNotBlank() && itemAudio.isNotBlank()) {
                            episodes.add(
                                PodcastEpisode(
                                    id = itemAudio.hashCode().toString(),
                                    feedTitle = channelTitle,
                                    title = itemTitle,
                                    audioUrl = itemAudio,
                                    durationMs = itemDurationMs,
                                    pubDate = itemPubDate,
                                    artworkUrl = itemArt ?: channelArt
                                )
                            )
                        }
                        inItem = false
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return Triple(channelTitle, channelArt, episodes)
    }

    private fun parsePodcastDuration(raw: String): Long {
        val parts = raw.split(":").mapNotNull { it.trim().toLongOrNull() }
        val sec = when (parts.size) {
            1 -> parts[0]
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 1800L
        }
        return (sec * 1000L).coerceAtLeast(60_000L)
    }

    private fun defaultFeeds(): List<PodcastFeed> = listOf(
        PodcastFeed("https://feeds.npr.org/510289/podcast.xml", "NPR Planet Money", "NPR"),
        PodcastFeed("https://feeds.simplecast.com/54nAGcIl", "The Daily", "The New York Times"),
        PodcastFeed("https://feeds.megaphone.fm/vergecast", "The Vergecast", "The Verge"),
        PodcastFeed("https://feeds.npr.org/510309/podcast.xml", "NPR All Songs Considered", "NPR Music")
    )

    private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap()): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 15000
            setRequestProperty("User-Agent", "MusicBeeMobile/1.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun httpPostJson(urlStr: String, jsonBody: String, headers: Map<String, String>): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 15000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", "MusicBeeMobile/1.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
