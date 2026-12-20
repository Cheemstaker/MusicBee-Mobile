package com.musicbee.mobile.data.streaming

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.musicbee.mobile.data.model.SpotifyState
import com.musicbee.mobile.data.model.SpotifyTrackItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Isolated Spotify OAuth 2.0 PKCE + Web API + Spotify Connect client.
 * - Redirect URI: musicbeemobile://spotify-callback
 * - No client secret required (uses PKCE code_verifier / code_challenge)
 * - Fetches Liked Songs and triggers playback on the user's Spotify Premium device
 */
class SpotifyClient(private val context: Context) {

    companion object {
        const val REDIRECT_URI = "musicbeemobile://spotify-callback"
        private const val SCOPES = "user-library-read user-read-playback-state user-modify-playback-state playlist-read-private"
    }

    private val prefs = context.getSharedPreferences("musicbee_spotify", Context.MODE_PRIVATE)
    private val gson = Gson()

    private val _state = MutableStateFlow(loadSavedState())
    val state: StateFlow<SpotifyState> = _state.asStateFlow()

    private var pendingCodeVerifier: String = ""

    private fun loadSavedState(): SpotifyState {
        val clientId = prefs.getString("client_id", "") ?: ""
        val accessToken = prefs.getString("access_token", "") ?: ""
        val displayName = prefs.getString("display_name", "") ?: ""
        val connected = clientId.isNotBlank() && accessToken.isNotBlank()
        return SpotifyState(
            clientId = clientId,
            isConnected = connected,
            displayName = displayName,
            statusMessage = if (connected) "Connected as $displayName" else "Enter your free Spotify Client ID (redirect URI: $REDIRECT_URI)"
        )
    }

    fun buildAuthorizationIntent(clientId: String): Intent {
        val cleanId = clientId.trim()
        prefs.edit().putString("client_id", cleanId).apply()
        _state.update { it.copy(clientId = cleanId, statusMessage = "Opening Spotify login...") }

        val verifier = generateCodeVerifier()
        pendingCodeVerifier = verifier
        prefs.edit().putString("pending_verifier", verifier).apply()
        val challenge = generateCodeChallenge(verifier)

        val authUrl = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", cleanId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("scope", SCOPES)
            .build()

        return Intent(Intent.ACTION_VIEW, authUrl).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun handleAuthCallback(callbackUri: Uri) = withContext(Dispatchers.IO) {
        val error = callbackUri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            _state.update { it.copy(statusMessage = "Spotify auth cancelled: $error", isLoading = false) }
            return@withContext
        }
        val code = callbackUri.getQueryParameter("code") ?: return@withContext
        val clientId = prefs.getString("client_id", "") ?: return@withContext
        val verifier = pendingCodeVerifier.ifBlank { prefs.getString("pending_verifier", "") ?: "" }

        _state.update { it.copy(isLoading = true, statusMessage = "Exchanging Spotify token...") }

        try {
            val form = mapOf(
                "client_id" to clientId,
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "code_verifier" to verifier
            ).entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

            val tokenBody = httpRequest("POST", "https://accounts.spotify.com/api/token", form, "application/x-www-form-urlencoded", null)
            val tokenObj = gson.fromJson(tokenBody, JsonObject::class.java)
            val accessToken = tokenObj.get("access_token")?.asString
                ?: throw RuntimeException("No access_token returned")
            val refreshToken = tokenObj.get("refresh_token")?.asString ?: ""

            val meBody = httpRequest("GET", "https://api.spotify.com/v1/me", null, null, accessToken)
            val meObj = gson.fromJson(meBody, JsonObject::class.java)
            val displayName = meObj.get("display_name")?.asString ?: meObj.get("id")?.asString ?: "Spotify User"

            prefs.edit()
                .putString("access_token", accessToken)
                .putString("refresh_token", refreshToken)
                .putString("display_name", displayName)
                .apply()

            _state.update {
                it.copy(
                    isConnected = true,
                    displayName = displayName,
                    statusMessage = "Connected as $displayName — loading Liked Songs..."
                )
            }
            refreshLikedTracks()
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isLoading = false,
                    statusMessage = "Spotify login failed: ${e.message}"
                )
            }
        }
    }

    suspend fun refreshLikedTracks() = withContext(Dispatchers.IO) {
        var token = prefs.getString("access_token", "") ?: return@withContext
        if (token.isBlank()) return@withContext
        _state.update { it.copy(isLoading = true, statusMessage = "Loading Liked Songs...") }
        try {
            val allTracks = mutableListOf<SpotifyTrackItem>()
            var nextUrl: String? = "https://api.spotify.com/v1/me/tracks?limit=50&offset=0"
            var totalCount = 0
            var pageCount = 0
            val maxPages = 40 // Up to 2,000 liked songs

            while (nextUrl != null && pageCount < maxPages) {
                val body = try {
                    httpRequest("GET", nextUrl, null, null, token)
                } catch (e: Exception) {
                    if (e.message?.contains("HTTP 401") == true) {
                        val refreshed = tryRefreshAccessToken()
                        if (refreshed != null) {
                            token = refreshed
                            httpRequest("GET", nextUrl, null, null, token)
                        } else {
                            throw e
                        }
                    } else {
                        throw e
                    }
                }

                val root = gson.fromJson(body, JsonObject::class.java) ?: break
                if (totalCount == 0) {
                    totalCount = root.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                }
                val items = root.getAsJsonArray("items")
                val pageTracks = items?.mapNotNull { el ->
                    val trackObj = el.asJsonObject.getAsJsonObject("track") ?: return@mapNotNull null
                    val uri = trackObj.get("uri")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
                    val title = trackObj.get("name")?.takeIf { !it.isJsonNull }?.asString ?: "Unknown"
                    val artistsArr = trackObj.getAsJsonArray("artists")
                    val artist = artistsArr?.joinToString(", ") {
                        it.asJsonObject.get("name")?.asString ?: ""
                    }?.ifBlank { "Unknown Artist" } ?: "Unknown Artist"
                    val albumObj = trackObj.getAsJsonObject("album")
                    val album = albumObj?.get("name")?.takeIf { !it.isJsonNull }?.asString ?: ""
                    val images = albumObj?.getAsJsonArray("images")
                    val artUrl = if (images != null && images.size() > 0) images[0].asJsonObject.get("url")?.asString else null
                    val durationMs = trackObj.get("duration_ms")?.takeIf { !it.isJsonNull }?.asLong ?: 180_000L
                    SpotifyTrackItem(uri, title, artist, album, durationMs, artUrl)
                } ?: emptyList()

                allTracks.addAll(pageTracks)
                pageCount++
                nextUrl = root.get("next")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }

                // Stream pages into UI progressively so the user sees tracks immediately
                val snapshot = allTracks.distinctBy { it.uri }
                val progressText = if (nextUrl != null && totalCount > snapshot.size) {
                    "Connected as ${_state.value.displayName} • Loading ${snapshot.size} / $totalCount Liked Songs..."
                } else {
                    "Connected as ${_state.value.displayName} • ${snapshot.size} Liked Songs"
                }
                _state.update {
                    it.copy(
                        isLoading = nextUrl != null && pageCount < maxPages,
                        tracks = snapshot,
                        statusMessage = progressText
                    )
                }
                if (nextUrl != null) {
                    Thread.sleep(75L) // Gentle pacing to respect Spotify rate limits
                }
            }

            val finalTracks = allTracks.distinctBy { it.uri }
            _state.update {
                it.copy(
                    isLoading = false,
                    tracks = finalTracks,
                    statusMessage = "Connected as ${it.displayName} • ${finalTracks.size} Liked Songs"
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isLoading = false,
                    statusMessage = "Could not load Spotify tracks: ${e.message}"
                )
            }
        }
    }

    private fun tryRefreshAccessToken(): String? {
        val clientId = prefs.getString("client_id", "")?.trim().orEmpty()
        val refreshToken = prefs.getString("refresh_token", "")?.trim().orEmpty()
        if (clientId.isBlank() || refreshToken.isBlank()) return null
        return try {
            val form = mapOf(
                "client_id" to clientId,
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken
            ).entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
            val body = httpRequest("POST", "https://accounts.spotify.com/api/token", form, "application/x-www-form-urlencoded", null)
            val obj = gson.fromJson(body, JsonObject::class.java)
            val newAccess = obj?.get("access_token")?.takeIf { !it.isJsonNull }?.asString ?: return null
            val newRefresh = obj.get("refresh_token")?.takeIf { !it.isJsonNull }?.asString
            prefs.edit().apply {
                putString("access_token", newAccess)
                if (!newRefresh.isNullOrBlank()) putString("refresh_token", newRefresh)
            }.apply()
            newAccess
        } catch (_: Exception) {
            null
        }
    }

    suspend fun playSpotifyUri(track: SpotifyTrackItem) = withContext(Dispatchers.IO) {
        val token = prefs.getString("access_token", "") ?: ""
        if (token.isNotBlank()) {
            try {
                val payload = gson.toJson(mapOf("uris" to listOf(track.uri)))
                httpRequest("PUT", "https://api.spotify.com/v1/me/player/play", payload, "application/json", token)
                _state.update { it.copy(statusMessage = "Playing on Spotify Connect: ${track.title}") }
                return@withContext
            } catch (_: Exception) {
                // Fall back to opening the track directly in the Spotify Android app
            }
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(track.uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            _state.update { it.copy(statusMessage = "Opened in Spotify app: ${track.title}") }
        } catch (_: Exception) {
            _state.update { it.copy(statusMessage = "Open the Spotify app on your phone first so Spotify Connect is active") }
        }
    }

    fun disconnect() {
        prefs.edit().remove("access_token").remove("refresh_token").remove("display_name").apply()
        _state.update {
            it.copy(
                isConnected = false,
                displayName = "",
                tracks = emptyList(),
                statusMessage = "Disconnected from Spotify"
            )
        }
    }

    private fun httpRequest(
        method: String,
        urlStr: String,
        body: String?,
        contentType: String?,
        bearerToken: String?
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 15000
            if (bearerToken != null) setRequestProperty("Authorization", "Bearer $bearerToken")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (body != null) doOutput = true
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
