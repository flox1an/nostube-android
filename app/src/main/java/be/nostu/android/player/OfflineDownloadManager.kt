package be.nostu.android.player

import android.content.Context
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.local.DownloadDao
import be.nostu.android.data.local.DownloadEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

/**
 * Downloads videos locally into app-private storage so they play seamlessly offline.
 * Supports Blossom URL ladder fallback during download and live progress tracking in Room.
 */
class OfflineDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadsDir: File by lazy {
        File(context.filesDir, "offline_videos").apply { mkdirs() }
    }

    fun observeDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeDownloads()

    suspend fun getCompletedFilePath(videoId: String): String? {
        val entry = downloadDao.getByVideoId(videoId) ?: return null
        return if (entry.status == "COMPLETED" && File(entry.localFilePath).exists()) {
            entry.localFilePath
        } else null
    }

    fun startDownload(video: VideoItem) {
        val urls = video.allPlaybackUrls.filterNot { it.substringBefore('?').endsWith(".m3u8", true) }
        if (urls.isEmpty()) return
        val quality = video.variants.firstOrNull { !it.isHls }?.qualityLabel ?: "MP4"
        val outFile = File(downloadsDir, "${video.id}.mp4")

        scope.launch {
            downloadDao.upsert(
                DownloadEntity(
                    videoId = video.id,
                    localFilePath = outFile.absolutePath,
                    fileSizeBytes = 0L,
                    qualityLabel = quality,
                    status = "DOWNLOADING",
                    progress = 0f
                )
            )

            var succeeded = false
            for (url in urls) {
                val ok = runCatching {
                    val req = Request.Builder().url(url).get().build()
                    MediaCacheProvider.okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        val body = resp.body ?: error("Empty body")
                        val total = body.contentLength()
                        var written = 0L
                        var lastEmit = 0L
                        FileOutputStream(outFile).use { fos ->
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    fos.write(buf, 0, n)
                                    written += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit > 350 && total > 0) {
                                        lastEmit = now
                                        downloadDao.upsert(
                                            DownloadEntity(
                                                videoId = video.id,
                                                localFilePath = outFile.absolutePath,
                                                fileSizeBytes = written,
                                                qualityLabel = quality,
                                                status = "DOWNLOADING",
                                                progress = (written.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        downloadDao.upsert(
                            DownloadEntity(
                                videoId = video.id,
                                localFilePath = outFile.absolutePath,
                                fileSizeBytes = written,
                                qualityLabel = quality,
                                status = "COMPLETED",
                                progress = 1f
                            )
                        )
                    }
                    true
                }.getOrDefault(false)

                if (ok) {
                    succeeded = true
                    break
                }
            }

            if (!succeeded) {
                outFile.delete()
                downloadDao.upsert(
                    DownloadEntity(
                        videoId = video.id,
                        localFilePath = outFile.absolutePath,
                        fileSizeBytes = 0L,
                        qualityLabel = quality,
                        status = "FAILED",
                        progress = 0f
                    )
                )
            }
        }
    }

    fun deleteDownload(videoId: String) {
        scope.launch {
            downloadDao.getByVideoId(videoId)?.let { File(it.localFilePath).delete() }
            downloadDao.delete(videoId)
        }
    }
}
