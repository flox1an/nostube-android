package be.nostu.android.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import be.nostu.android.util.ignoringErrors
import java.io.IOException

/**
 * Custom Media3 DataSource providing transparent Blossom failover for BOTH:
 * - Progressive MP4/WebM streams
 * - HLS master playlists, variant playlists, and individual `.ts`/`.m4s` segments!
 *
 * Whenever a Blossom server times out, 404s, or drops a connection during `open()`,
 * this DataSource automatically retries the next candidate from the active `PlaybackUrlLadder`
 * and notifies the player UI of the active mirror without interrupting playback.
 */
@OptIn(UnstableApi::class)
class BlossomFailoverDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val ladderProvider: () -> PlaybackUrlLadder?,
    private val onMirrorResolved: (requestedUrl: String, resolvedUrl: String, wasFailover: Boolean) -> Unit
) : DataSource {

    private var activeDataSource: DataSource? = null
    private var requestedUri: Uri? = null
    private val transferListeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        activeDataSource?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        requestedUri = dataSpec.uri
        val rawUrl = dataSpec.uri.toString()

        // Local file:// or content:// URIs bypass Blossom failover
        val scheme = dataSpec.uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            val ds = createUpstream()
            activeDataSource = ds
            return ds.open(dataSpec)
        }

        val ladder = ladderProvider()
        val candidates = ladder?.candidatesFor(rawUrl)?.takeIf { it.isNotEmpty() } ?: listOf(rawUrl)

        var lastError: IOException? = null
        for ((index, candidateUrl) in candidates.withIndex()) {
            val ds = createUpstream()
            val candidateSpec = dataSpec.buildUpon()
                .setUri(Uri.parse(candidateUrl))
                .build()
            try {
                val length = ds.open(candidateSpec)
                activeDataSource = ds
                onMirrorResolved(rawUrl, candidateUrl, index > 0 || candidateUrl != rawUrl)
                return length
            } catch (e: IOException) {
                lastError = e
                ignoringErrors { ds.close() }
                ladder?.markFailed(candidateUrl)
            }
        }
        throw lastError ?: IOException("All Blossom mirrors failed for $rawUrl")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return activeDataSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    /**
     * Keep the requested flat Blossom URI as the base URI (mirroring hls-blossom-loader.ts):
     * Blossom servers may redirect to internal bucket paths; keeping the flat root URI
     * ensures relative HLS playlist segment URIs resolve cleanly.
     */
    override fun getUri(): Uri? =
        if (ladderProvider() != null) requestedUri ?: activeDataSource?.uri
        else activeDataSource?.uri ?: requestedUri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeDataSource?.responseHeaders ?: emptyMap()

    override fun close() {
        ignoringErrors { activeDataSource?.close() }
        activeDataSource = null
    }

    private fun createUpstream(): DataSource =
        upstreamFactory.createDataSource().also { ds ->
            transferListeners.forEach { ds.addTransferListener(it) }
        }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val ladderProvider: () -> PlaybackUrlLadder?,
        private val onMirrorResolved: (requestedUrl: String, resolvedUrl: String, wasFailover: Boolean) -> Unit
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            BlossomFailoverDataSource(upstreamFactory, ladderProvider, onMirrorResolved)
    }
}
