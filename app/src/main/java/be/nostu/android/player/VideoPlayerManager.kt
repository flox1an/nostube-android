package be.nostu.android.player
import be.nostu.android.R

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.DefaultNosTubeConfig
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.core.nostr.VideoVariant
import be.nostu.android.data.repository.VideoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Playback position, refreshed every 500 ms. Kept apart from [PlayerUiState] so only the player
 * surfaces that show it recompose with it — the app root reads [PlayerUiState] and would otherwise
 * recompose twice a second for the whole time something plays.
 */
@Immutable
data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

@Immutable
data class PlayerUiState(
    val activeVideo: VideoItem? = null,
    val isExpanded: Boolean = false,
    val isFullscreen: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val firstFrameRendered: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val selectedVariantIndex: Int = 0,
    val activeUrlHost: String? = null,
    val failoverNotice: String? = null,
    val errorMessage: String? = null,
    val captionsEnabled: Boolean = false,
    val isPlayingOfflineFile: Boolean = false
)

/**
 * Flagship Media3 ExoPlayer controller powering NosTube's Watch screen & Mini-Player.
 * Features:
 * - Fast-start LoadControl + 512MB Media3 SimpleCache
 * - Automatic Blossom URL Ladder failover on PlaybackException
 * - Local offline download priority when available
 * - Multi-resolution variant switching, playback speed, WebVTT subtitles, chapter seeking
 * - Automatic watch-progress persistence to Room
 */
@OptIn(UnstableApi::class)
class VideoPlayerManager(
    private val context: Context,
    private val videoRepository: VideoRepository,
    private val offlineDownloadManager: OfflineDownloadManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    private var urlLadder: List<String> = emptyList()
    private var currentLadderIndex: Int = 0
    private var liveRetryCount: Int = 0
    private var liveRetryJob: Job? = null
    private var progressJob: Job? = null
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null

    /** Ensures [PlaybackService] is attached so Media3 exposes lock-screen/notification controls and background audio. */
    private fun ensurePlaybackServiceConnected() {
        if (mediaControllerFuture != null) return
        val appContext = context.applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        mediaControllerFuture = MediaController.Builder(appContext, token).buildAsync()
    }

    @Volatile
    private var activeBlossomLadder: PlaybackUrlLadder? = null

    @Volatile
    private var configuredBlossomServers: List<BlossomServerConfig> = DefaultNosTubeConfig.DEFAULT_BLOSSOM_SERVERS

    fun updateBlossomServers(servers: List<BlossomServerConfig>) {
        configuredBlossomServers = servers
    }

    private val blossomDataSourceFactory by lazy {
        BlossomFailoverDataSource.Factory(
            upstreamFactory = OkHttpDataSource.Factory(MediaCacheProvider.okHttpClient)
                .setUserAgent("NosTube-Android/0.1 (Media3)"),
            ladderProvider = { activeBlossomLadder },
            onMirrorResolved = { _, resolvedUrl, wasFailover ->
                val host = Uri.parse(resolvedUrl).host ?: return@Factory
                scope.launch {
                    _uiState.update { cur ->
                        cur.copy(
                            activeUrlHost = host,
                            failoverNotice = if (wasFailover) context.getString(R.string.player_mirror_failover, host) else cur.failoverNotice
                        )
                    }
                }
            }
        )
    }

    /** Direct uncached OkHttp MediaSourceFactory for live HLS streams so playlists are never served stale from SimpleCache. */
    private val liveMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(
            OkHttpDataSource.Factory(MediaCacheProvider.okHttpClient)
                .setUserAgent("NosTube-Android/0.1 (Media3)")
        )
    }

    @Volatile
    private var playerInitialized = false

    val exoPlayer: ExoPlayer by lazy {
        playerInitialized = true
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    MediaCacheProvider.createCacheDataSourceFactory(context, blossomDataSourceFactory)
                )
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 60_000, 1_000, 2_500)
                    .build()
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { player ->
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _uiState.update { it.copy(isPlaying = isPlaying) }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _uiState.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
                        if (playbackState == Player.STATE_READY) {
                            liveRetryCount = 0
                        }
                        _progress.update { it.copy(durationMs = player.duration.coerceAtLeast(0L)) }
                    }

                    override fun onRenderedFirstFrame() {
                        _uiState.update { it.copy(firstFrameRendered = true) }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        attemptBlossomFailover(error)
                    }
                })
                startProgressTicker()
            }
    }

    fun playVideo(video: VideoItem, expand: Boolean = true) {
        scope.launch {
            val existing = _uiState.value.activeVideo
            if (existing?.id == video.id) {
                _uiState.update { it.copy(isExpanded = expand) }
                if (!exoPlayer.isPlaying) exoPlayer.play()
                return@launch
            }

            if (video.isLive) {
                liveRetryJob?.cancel()
                liveRetryCount = 0
                val urls = video.allPlaybackUrls
                if (urls.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            activeVideo = video,
                            isExpanded = expand,
                            errorMessage = context.getString(R.string.player_no_media_url)
                        )
                    }
                    return@launch
                }
                activeBlossomLadder = null
                urlLadder = urls
                currentLadderIndex = 0
                _uiState.update {
                    it.copy(
                        activeVideo = video,
                        isExpanded = expand,
                        isFullscreen = false,
                        firstFrameRendered = false,
                        selectedVariantIndex = 0,
                        activeUrlHost = Uri.parse(urls[0]).host,
                        failoverNotice = null,
                        errorMessage = null,
                        isPlayingOfflineFile = false
                    )
                }
                prepareUrl(urls[0], video, 0L)
                return@launch
            }

            // Check if downloaded offline first
            val offlinePath = offlineDownloadManager.getCompletedFilePath(video.id)
            val resumeMs = videoRepository.getWatchProgress(video.id)

            if (offlinePath != null && File(offlinePath).exists()) {
                urlLadder = listOf(Uri.fromFile(File(offlinePath)).toString())
                currentLadderIndex = 0
                _uiState.update {
                    it.copy(
                        activeVideo = video,
                        isExpanded = expand,
                        isFullscreen = false,
                        firstFrameRendered = false,
                        selectedVariantIndex = 0,
                        activeUrlHost = context.getString(R.string.watch_offline),
                        failoverNotice = null,
                        errorMessage = null,
                        isPlayingOfflineFile = true
                    )
                }
                prepareUrl(urlLadder[0], video, resumeMs)
            } else {
                val ladder = PlaybackUrlLadder(
                    initialUrls = video.allPlaybackUrls,
                    blossomServers = configuredBlossomServers,
                    sha256Hint = video.sha256,
                    authorPubkey = video.pubkey
                )
                activeBlossomLadder = ladder
                urlLadder = ladder.allUrls.ifEmpty { video.allPlaybackUrls }
                currentLadderIndex = 0
                // Background NIP-94 (kind 1063) URL discovery for live mirror enrichment
                video.sha256?.let { hash ->
                    videoRepository.discoverAlternativeUrls(hash) { discovered ->
                        if (ladder.mergeDiscovered(discovered)) {
                            urlLadder = ladder.allUrls
                        }
                    }
                }
                if (urlLadder.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            activeVideo = video,
                            isExpanded = expand,
                            errorMessage = context.getString(R.string.player_no_media_url)
                        )
                    }
                    return@launch
                }
                val initialUrl = urlLadder[0]
                _uiState.update {
                    it.copy(
                        activeVideo = video,
                        isExpanded = expand,
                        isFullscreen = false,
                        firstFrameRendered = false,
                        selectedVariantIndex = 0,
                        activeUrlHost = Uri.parse(initialUrl).host,
                        failoverNotice = null,
                        errorMessage = null,
                        isPlayingOfflineFile = false
                    )
                }
                prepareUrl(initialUrl, video, resumeMs)
            }
        }
    }

    private fun prepareUrl(url: String, video: VideoItem, startPositionMs: Long) {
        ensurePlaybackServiceConnected()
        val subtitleConfigs = video.subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(MimeTypes.TEXT_VTT)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .build()
        }

        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setSubtitleConfigurations(subtitleConfigs)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(video.title)
                    .setArtworkUri(video.thumbnailUrl?.let { Uri.parse(it) })
                    .build()
            )
            .build()

        if (video.isLive) {
            exoPlayer.setMediaSource(liveMediaSourceFactory.createMediaSource(mediaItem))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }

        exoPlayer.setMediaItem(mediaItem)
        if (startPositionMs > 2_000L) {
            exoPlayer.seekTo(startPositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private fun attemptBlossomFailover(error: PlaybackException) {
        val video = _uiState.value.activeVideo ?: return
        if (video.isLive) {
            val nextIndex = currentLadderIndex + 1
            if (nextIndex < urlLadder.size) {
                currentLadderIndex = nextIndex
                val nextUrl = urlLadder[nextIndex]
                prepareUrl(nextUrl, video, 0L)
                return
            }
            if (liveRetryCount < 2) {
                liveRetryCount++
                val retryUrl = urlLadder.firstOrNull() ?: return
                liveRetryJob?.cancel()
                liveRetryJob = scope.launch {
                    delay(1_500L)
                    if (_uiState.value.activeVideo?.id == video.id) {
                        currentLadderIndex = 0
                        _uiState.update { it.copy(errorMessage = null) }
                        prepareUrl(retryUrl, video, 0L)
                    }
                }
                return
            }
            _uiState.update {
                it.copy(
                    errorMessage = context.getString(R.string.player_all_mirrors_failed, error.errorCodeName)
                )
            }
            return
        }
        val nextIndex = currentLadderIndex + 1
        if (nextIndex < urlLadder.size) {
            currentLadderIndex = nextIndex
            val nextUrl = urlLadder[nextIndex]
            val nextHost = Uri.parse(nextUrl).host ?: context.getString(R.string.player_mirror)
            val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
            _uiState.update {
                it.copy(
                    activeUrlHost = nextHost,
                    failoverNotice = context.getString(R.string.player_switched_mirror, nextHost),
                    errorMessage = null
                )
            }
            prepareUrl(nextUrl, video, currentPos)
        } else {
            _uiState.update {
                it.copy(
                    errorMessage = context.getString(R.string.player_all_mirrors_failed, error.errorCodeName)
                )
            }
        }
    }

    fun retry() {
        val video = _uiState.value.activeVideo ?: return
        liveRetryJob?.cancel()
        liveRetryCount = 0
        currentLadderIndex = 0
        _uiState.update { it.copy(errorMessage = null, failoverNotice = null) }
        val resumePos = if (video.isLive) 0L else exoPlayer.currentPosition.coerceAtLeast(0L)
        urlLadder.firstOrNull()?.let { prepareUrl(it, video, resumePos) }
    }

    fun selectVariant(index: Int) {
        val video = _uiState.value.activeVideo ?: return
        val variant: VideoVariant = video.variants.getOrNull(index) ?: return
        val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        urlLadder = listOf(variant.url) + variant.fallbackUrls
        currentLadderIndex = 0
        _uiState.update {
            it.copy(
                selectedVariantIndex = index,
                activeUrlHost = Uri.parse(variant.url).host,
                failoverNotice = context.getString(R.string.player_quality, variant.qualityLabel),
                errorMessage = null
            )
        }
        prepareUrl(variant.url, video, currentPos)
    }

    fun togglePlayPause() {
        if (!playerInitialized) return
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun pause() {
        if (!playerInitialized) return
        if (exoPlayer.isPlaying) exoPlayer.pause()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _progress.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun seekBy(deltaMs: Long) {
        val isLive = _uiState.value.activeVideo?.isLive == true
        val dur = exoPlayer.duration
        if (isLive && (dur <= 0L || (deltaMs > 0L && exoPlayer.currentPosition + deltaMs >= dur))) {
            seekToLiveEdge()
            return
        }
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, dur.coerceAtLeast(0L))
        seekTo(target)
    }

    fun seekToLiveEdge() {
        if (!playerInitialized) return
        exoPlayer.seekToDefaultPosition()
        if (!exoPlayer.isPlaying) exoPlayer.play()
    }

    fun setPlaybackSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed)
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleCaptions() {
        val next = !_uiState.value.captionsEnabled
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !next)
            .build()
        _uiState.update { it.copy(captionsEnabled = next) }
    }

    fun expandPlayer() {
        _uiState.update { it.copy(isExpanded = true) }
    }

    fun minimizePlayer() {
        _uiState.update { it.copy(isExpanded = false, isFullscreen = false) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    fun dismissPlayer() {
        liveRetryJob?.cancel()
        liveRetryCount = 0
        if (playerInitialized) {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
        _uiState.value = PlayerUiState()
        _progress.value = PlaybackProgress()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var tickCount = 0
            while (true) {
                delay(500)
                val video = _uiState.value.activeVideo
                if (video != null && exoPlayer.playbackState != Player.STATE_IDLE) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    _progress.update { it.copy(positionMs = pos, durationMs = dur) }
                    tickCount++
                    if (!video.isLive && tickCount % 10 == 0 && dur > 0L) {
                        videoRepository.saveWatchProgress(video.id, pos, dur)
                    }
                }
            }
        }
    }

    fun release() {
        liveRetryJob?.cancel()
        progressJob?.cancel()
        mediaControllerFuture?.let { MediaController.releaseFuture(it) }
        mediaControllerFuture = null
        if (playerInitialized) {
            exoPlayer.release()
        }
    }
}
