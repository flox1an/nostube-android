package be.nostu.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos WHERE isShort = 0 ORDER BY publishedAt DESC LIMIT :limit")
    fun observeLongVideos(limit: Int = 120): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE isShort = 1 ORDER BY publishedAt DESC LIMIT :limit")
    fun observeShorts(limit: Int = 80): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE pubkey = :pubkey ORDER BY publishedAt DESC")
    fun observeByAuthor(pubkey: String): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE pubkey IN (:pubkeys) ORDER BY publishedAt DESC LIMIT :limit")
    fun observeByAuthors(pubkeys: List<String>, limit: Int = 100): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VideoEntity?

    @Query("SELECT * FROM videos WHERE pubkey = :pubkey AND kind = :kind AND dTag = :dTag ORDER BY createdAt DESC LIMIT 1")
    suspend fun getByCoordinate(pubkey: String, kind: Int, dTag: String): VideoEntity?

    @Query("DELETE FROM videos WHERE pubkey = :pubkey AND kind = :kind AND dTag = :dTag")
    suspend fun deleteByCoordinate(pubkey: String, kind: Int, dTag: String)

    @Query("SELECT * FROM videos WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<VideoEntity?>

    @Query(
        """
        SELECT * FROM videos
        WHERE title LIKE '%' || :query || '%'
           OR description LIKE '%' || :query || '%'
           OR hashtagsJson LIKE '%' || :query || '%'
        ORDER BY publishedAt DESC
        LIMIT 80
        """
    )
    fun searchLocal(query: String): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<VideoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(videos: List<VideoEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(video: VideoEntity)

    @Query("DELETE FROM videos WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE videos SET zapTotalSats = zapTotalSats + :deltaSats WHERE id = :videoId")
    suspend fun addZapSats(videoId: String, deltaSats: Long)

    @Query("UPDATE videos SET reactionCount = reactionCount + 1 WHERE id = :videoId")
    suspend fun incrementReactions(videoId: String)

    @Query("UPDATE videos SET reactionCount = :reactionCount, zapTotalSats = :zapTotalSats WHERE id = :videoId")
    suspend fun updateEngagement(videoId: String, reactionCount: Int, zapTotalSats: Long)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE pubkey = :pubkey LIMIT 1")
    fun observeByPubkey(pubkey: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM profiles WHERE pubkey = :pubkey LIMIT 1")
    suspend fun getByPubkey(pubkey: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(profiles: List<ProfileEntity>)
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC LIMIT 100")
    fun observeHistory(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE videoId = :videoId LIMIT 1")
    suspend fun getProgress(videoId: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history")
    suspend fun clearAll()
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query("SELECT videoId FROM playlist_items WHERE playlistId = :playlistId ORDER BY addedAt DESC")
    fun observeVideoIds(playlistId: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addItem(item: PlaylistItemEntity)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeItem(playlistId: String, videoId: String)
}

@Dao
interface SubscriptionDao {
    @Query("SELECT pubkey FROM subscriptions ORDER BY subscribedAt DESC")
    fun observeSubscribedPubkeys(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun subscribe(entry: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE pubkey = :pubkey")
    suspend fun unsubscribe(pubkey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(entries: List<SubscriptionEntity>)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY downloadedAt DESC")
    fun observeDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE videoId = :videoId LIMIT 1")
    suspend fun getByVideoId(videoId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE videoId = :videoId")
    suspend fun delete(videoId: String)
}

@Dao
interface TrustScoreDao {
    @Query("SELECT * FROM trust_scores")
    suspend fun getAll(): List<TrustScoreEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<TrustScoreEntity>)

    @Query("DELETE FROM trust_scores WHERE updatedAt < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)
}
