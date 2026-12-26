package be.nostu.android

import android.app.Application
import android.os.Build
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.LiveChatManager
import be.nostu.android.core.nostr.OutgoingDeliveryManager
import be.nostu.android.core.nostr.RelayPool
import be.nostu.android.core.nostr.SearchClient
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.TrustScoreManager
import be.nostu.android.core.nostr.ZapManager
import be.nostu.android.data.local.AppPreferences
import be.nostu.android.data.local.NosTubeDatabase
import be.nostu.android.data.repository.OwnUploadCleanup
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.player.MediaCacheProvider
import be.nostu.android.player.OfflineDownloadManager
import be.nostu.android.player.VideoPlayerManager
import be.nostu.android.util.ignoringErrors
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.TimeUnit

class NosTubeApplication : Application(), SingletonImageLoader.Factory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: NosTubeDatabase
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var relayPool: RelayPool
        private set
    lateinit var signerManager: SignerManager
        private set
    lateinit var blossomClient: BlossomClient
        private set
    lateinit var zapManager: ZapManager
        private set
    lateinit var deliveryManager: OutgoingDeliveryManager
        private set
    lateinit var liveChatManager: LiveChatManager
        private set
    lateinit var searchClient: SearchClient
        private set
    lateinit var trustScoreManager: TrustScoreManager
        private set
    lateinit var videoRepository: VideoRepository
        private set
    lateinit var offlineDownloadManager: OfflineDownloadManager
        private set
    lateinit var playerManager: VideoPlayerManager
        private set

    val thumbnailCacheDir: File by lazy {
        File(filesDir, "thumbnail_cache").apply { mkdirs() }
    }

    /**
     * Long-lived Coil 3 ImageLoader:
     * - 250 MB persistent disk cache in `filesDir/thumbnail_cache` (survives OS temp cache sweeps)
     * - 25% RAM memory cache for instant 60fps scrolling
     * - Rewrites Cache-Control to 30 days immutable so content-addressed Blossom thumbnails never re-fetch
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val imageHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                if (response.isSuccessful) {
                    response.newBuilder()
                        .removeHeader("Pragma")
                        .removeHeader("Expires")
                        .header("Cache-Control", "public, max-age=2592000, immutable")
                        .build()
                } else {
                    response
                }
            }
            .build()

        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageHttpClient }))
                if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory())
                else add(GifDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(thumbnailCacheDir.toOkioPath())
                    .maxSizeBytes(250L * 1024L * 1024L) // 250 MB persistent thumbnail cache
                    .build()
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(120)
            .build()
    }

    fun thumbnailCacheSizeBytes(): Long =
        thumbnailCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearThumbnailCache() {
        ignoringErrors {
            SingletonImageLoader.get(this).diskCache?.clear()
            SingletonImageLoader.get(this).memoryCache?.clear()
        }
    }

    override fun onCreate() {
        super.onCreate()
        database = NosTubeDatabase.create(this)
        preferences = AppPreferences(this)
        relayPool = RelayPool()
        signerManager = SignerManager(this)
        blossomClient = BlossomClient()
        zapManager = ZapManager()
        deliveryManager = OutgoingDeliveryManager(relayPool, signerManager, appScope)
        liveChatManager = LiveChatManager(relayPool, signerManager, deliveryManager = deliveryManager)
        searchClient = SearchClient()
        trustScoreManager = TrustScoreManager(this, database.trustScoreDao())
        videoRepository = VideoRepository(database, relayPool, signerManager, preferences, deliveryManager)
        offlineDownloadManager = OfflineDownloadManager(this, database.downloadDao())
        playerManager = VideoPlayerManager(this, videoRepository, offlineDownloadManager)

        // Build the 512 MB media cache here on IO: otherwise the first video tap opens it on the main thread.
        appScope.launch { MediaCacheProvider.getCache(this@NosTubeApplication) }

        // Keep relay pool & Blossom fallback list synced with user settings
        appScope.launch {
            // Expired own uploads: their files go from the Blossom servers (automatic runs need a local key).
            ignoringErrors { OwnUploadCleanup.cleanExpired(preferences, signerManager) }
            preferences.settings
                .map { it.relays }
                .distinctUntilChanged()
                .collect { relays ->
                    relayPool.setRelays(relays)
                    videoRepository.refreshFeeds()
                }
        }
        appScope.launch {
            preferences.settings
                .map { it.privateRelays }
                .distinctUntilChanged()
                .collect { privateRelays ->
                    videoRepository.updatePrivateRelays(privateRelays)
                }
        }
        appScope.launch {
            preferences.settings
                .map { it.blossomServers }
                .distinctUntilChanged()
                .collect { servers ->
                    videoRepository.updateBlossomFallbackServers(servers.map { it.url })
                    playerManager.updateBlossomServers(servers)
                }
        }
        appScope.launch {
            signerManager.account
                .map { it.pubkeyHex }
                .distinctUntilChanged()
                .collect { pubkey ->
                    if (pubkey != null) {
                        videoRepository.syncOwnRelayList(pubkey)
                        videoRepository.syncSubscriptionsFromRelays(pubkey)
                        videoRepository.syncMuteListFromRelays(pubkey)
                        videoRepository.syncRelaySetsFromRelays(pubkey)
                        videoRepository.syncOwnLikesFromRelays(pubkey)
                        videoRepository.syncOwnZapsFromRelays(pubkey)
                        videoRepository.enqueueProfileFetch(pubkey, force = true)
                    } else {
                        videoRepository.clearOwnRelayList()
                        videoRepository.clearSubscriptions()
                        videoRepository.clearMuteList()
                        videoRepository.clearRelaySets()
                        videoRepository.clearOwnLikes()
                        videoRepository.clearOwnZaps()
                    }
                }
        }
    }
}
