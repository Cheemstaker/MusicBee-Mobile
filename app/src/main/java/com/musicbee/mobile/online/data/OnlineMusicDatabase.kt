package com.musicbee.mobile.online.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.musicbee.mobile.online.model.LicenseInfo
import com.musicbee.mobile.online.model.TrackSource
import com.musicbee.mobile.online.model.UnifiedTrack
import kotlinx.coroutines.flow.Flow

/**
 * Stores stable source + sourceTrackId (never relies on expiring stream URLs).
 */
@Entity(tableName = "online_favorites")
data class OnlineFavoriteEntity(
    @PrimaryKey val stableKey: String,
    val sourceName: String,
    val sourceTrackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val fallbackStreamUrl: String,
    val format: String,
    val bitrateKbps: Int,
    val country: String,
    val isLiveStream: Boolean,
    val providerName: String,
    val licenseType: String,
    val attributionText: String,
    val sourceUrl: String,
    val isDownloadable: Boolean,
    val savedAtMs: Long = System.currentTimeMillis()
) {
    fun toUnifiedTrack(): UnifiedTrack {
        val src = TrackSource.entries.find { it.name == sourceName } ?: TrackSource.RADIO_BROWSER
        return UnifiedTrack(
            source = src,
            sourceTrackId = sourceTrackId,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            durationMs = durationMs,
            artworkUrl = artworkUrl,
            streamUrl = fallbackStreamUrl,
            format = format,
            bitrateKbps = bitrateKbps,
            country = country,
            isLiveStream = isLiveStream,
            license = LicenseInfo(
                providerName = providerName,
                licenseType = licenseType,
                attributionText = attributionText,
                sourceUrl = sourceUrl,
                isDownloadable = isDownloadable
            )
        )
    }

    companion object {
        fun fromUnifiedTrack(track: UnifiedTrack): OnlineFavoriteEntity = OnlineFavoriteEntity(
            stableKey = track.stableKey,
            sourceName = track.source.name,
            sourceTrackId = track.sourceTrackId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            genre = track.genre,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl,
            fallbackStreamUrl = track.streamUrl,
            format = track.format,
            bitrateKbps = track.bitrateKbps,
            country = track.country,
            isLiveStream = track.isLiveStream,
            providerName = track.license.providerName,
            licenseType = track.license.licenseType,
            attributionText = track.license.attributionText,
            sourceUrl = track.license.sourceUrl,
            isDownloadable = track.license.isDownloadable
        )
    }
}

@Entity(tableName = "recent_online_searches")
data class RecentOnlineSearchEntity(
    @PrimaryKey val query: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Dao
interface OnlineMusicDao {
    @Query("SELECT * FROM online_favorites ORDER BY savedAtMs DESC")
    fun observeFavorites(): Flow<List<OnlineFavoriteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorite(entity: OnlineFavoriteEntity)

    @Query("DELETE FROM online_favorites WHERE stableKey = :stableKey")
    suspend fun deleteFavorite(stableKey: String)

    @Query("SELECT EXISTS(SELECT 1 FROM online_favorites WHERE stableKey = :stableKey)")
    suspend fun isFavorite(stableKey: String): Boolean

    @Query("SELECT * FROM recent_online_searches ORDER BY timestampMs DESC LIMIT 10")
    fun observeRecentSearches(): Flow<List<RecentOnlineSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(entity: RecentOnlineSearchEntity)

    @Query("DELETE FROM recent_online_searches")
    suspend fun clearSearches()
}

@Database(
    entities = [OnlineFavoriteEntity::class, RecentOnlineSearchEntity::class],
    version = 1,
    exportSchema = false
)
abstract class OnlineMusicDatabase : RoomDatabase() {
    abstract fun onlineMusicDao(): OnlineMusicDao

    companion object {
        @Volatile
        private var INSTANCE: OnlineMusicDatabase? = null

        fun getInstance(context: Context): OnlineMusicDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OnlineMusicDatabase::class.java,
                    "online_music.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
