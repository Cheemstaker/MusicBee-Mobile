package com.musicbee.mobile.data.local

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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "track_metadata")
data class TrackMetadataEntity(
    @PrimaryKey val trackId: Long,
    val titleOverride: String? = null,
    val artistOverride: String? = null,
    val albumOverride: String? = null,
    val genreOverride: String? = null,
    val yearOverride: Int? = null,
    val rating: Float = 0f,
    val playCount: Int = 0,
    val isLoved: Boolean = false,
    val lyrics: String = "",
    val dirtyForSync: Boolean = false
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val trackIdsCsv: String = ""
)

@Entity(tableName = "saved_hosts")
data class SavedHostEntity(
    @PrimaryKey val ipAddress: String,
    val name: String,
    val port: Int = 3000,
    val lastConnectedMs: Long = System.currentTimeMillis()
)

@Dao
interface MusicBeeDao {
    @Query("SELECT * FROM track_metadata")
    fun observeAllMetadata(): Flow<List<TrackMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMetadata(metadata: TrackMetadataEntity)

    @Query("UPDATE track_metadata SET dirtyForSync = 0 WHERE dirtyForSync = 1")
    suspend fun clearSyncDirtyFlags()

    @Query("SELECT * FROM playlists ORDER BY id DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM saved_hosts ORDER BY lastConnectedMs DESC")
    fun observeSavedHosts(): Flow<List<SavedHostEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHost(host: SavedHostEntity)
}

@Database(
    entities = [
        TrackMetadataEntity::class,
        PlaylistEntity::class,
        SavedHostEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MusicBeeDatabase : RoomDatabase() {
    abstract fun musicBeeDao(): MusicBeeDao

    companion object {
        @Volatile
        private var INSTANCE: MusicBeeDatabase? = null

        fun getInstance(context: Context): MusicBeeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicBeeDatabase::class.java,
                    "musicbee_mobile.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
