package be.nostu.android.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoEntity::class,
        ProfileEntity::class,
        WatchHistoryEntity::class,
        PlaylistEntity::class,
        PlaylistItemEntity::class,
        SubscriptionEntity::class,
        DownloadEntity::class,
        TrustScoreEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class NosTubeDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
    abstract fun profileDao(): ProfileDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun downloadDao(): DownloadDao
    abstract fun trustScoreDao(): TrustScoreDao

    companion object {
        const val WATCH_LATER_PLAYLIST_ID = "watch_later"

        fun create(context: Context): NosTubeDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NosTubeDatabase::class.java,
                "nostube.db"
            )
                .fallbackToDestructiveMigration(true)
                .build()
    }
}
