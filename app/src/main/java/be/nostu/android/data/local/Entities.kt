package be.nostu.android.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "videos",
    indices = [
        Index(value = ["isShort", "publishedAt"]),
        Index(value = ["pubkey", "publishedAt"])
    ]
)
data class VideoEntity(
    @PrimaryKey val id: String,
    val kind: Int,
    val dTag: String?,
    val pubkey: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val blurhash: String?,
    val durationSeconds: Long,
    val publishedAt: Long,
    val createdAt: Long,
    val hashtagsJson: String,
    val variantsJson: String,
    val subtitlesJson: String,
    val chaptersJson: String,
    val contentWarning: String?,
    val isShort: Boolean,
    val relayUrl: String?,
    val zapTotalSats: Long = 0L,
    val reactionCount: Int = 0,
    val commentCount: Int = 0,
    val cachedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val pubkey: String,
    val name: String?,
    val displayName: String?,
    val picture: String?,
    val banner: String?,
    val about: String?,
    val nip05: String?,
    val lud16: String?,
    val lud06: String?,
    val website: String?,
    val updatedAt: Long
)

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"]
)
data class PlaylistItemEntity(
    val playlistId: String,
    val videoId: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val pubkey: String,
    val subscribedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val videoId: String,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val qualityLabel: String,
    val status: String, // DOWNLOADING, COMPLETED, FAILED
    val progress: Float = 0f,
    val downloadedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "trust_scores")
data class TrustScoreEntity(
    @PrimaryKey val pubkey: String,
    val score: Double, // 0.0 .. 1.0
    val updatedAt: Long = System.currentTimeMillis()
)
