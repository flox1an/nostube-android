package be.nostu.android.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import be.nostu.android.util.ignoringErrors
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Singleton Media3 disk cache (512 MB LRU) + OkHttp network DataSource.
 * Enables instant re-watching, smooth scrubbing, and resilient mobile streaming.
 */
@OptIn(UnstableApi::class)
object MediaCacheProvider {
    private const val MAX_CACHE_BYTES = 512L * 1024L * 1024L

    @Volatile
    private var simpleCache: SimpleCache? = null

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun getCache(context: Context): SimpleCache {
        return simpleCache ?: synchronized(this) {
            simpleCache ?: run {
                val cacheDir = File(context.cacheDir, "media3_video_cache")
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
                SimpleCache(cacheDir, evictor, dbProvider).also { simpleCache = it }
            }
        }
    }

    fun createCacheDataSourceFactory(
        context: Context,
        customHttpFactory: androidx.media3.datasource.DataSource.Factory? = null
    ): CacheDataSource.Factory {
        val httpFactory = customHttpFactory ?: OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("NosTube-Android/0.1 (Media3)")
        val upstream = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        return CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun cacheSizeBytes(context: Context): Long =
        runCatching { getCache(context).cacheSpace }.getOrDefault(0L)

    fun clearCache(context: Context) {
        ignoringErrors {
            val cache = getCache(context)
            cache.keys.toList().forEach { key -> cache.removeResource(key) }
        }
    }
}
