package be.nostu.android

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import be.nostu.android.clip.ui.ClipStudioScreen
import be.nostu.android.core.nostr.DeepLinkParser
import be.nostu.android.core.nostr.DeepLinkTarget
import be.nostu.android.core.nostr.FeedFilterPipeline
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.local.UserSettings
import be.nostu.android.data.repository.OwnUploadCleanup
import be.nostu.android.ui.components.CommentsBottomSheet
import be.nostu.android.ui.components.MiniPlayerBar
import be.nostu.android.ui.components.OutgoingDeliveryPill
import be.nostu.android.ui.components.OutgoingDeliverySheet
import be.nostu.android.ui.components.TrustFilterWarningDialog
import be.nostu.android.ui.components.ZapBottomSheet
import be.nostu.android.ui.components.ZapCelebrationOverlay
import be.nostu.android.ui.components.ZapConfirmationEvent
import be.nostu.android.ui.screens.ChannelScreen
import be.nostu.android.ui.screens.HomeScreen
import be.nostu.android.ui.screens.LibraryScreen
import be.nostu.android.ui.screens.SearchScreen
import be.nostu.android.ui.screens.ProfileEditorScreen
import be.nostu.android.ui.screens.SettingsScreen
import be.nostu.android.ui.screens.ShortsScreen
import be.nostu.android.ui.screens.SubscriptionsScreen
import be.nostu.android.ui.screens.UploadScreen
import be.nostu.android.ui.screens.WatchScreen
import be.nostu.android.ui.theme.NosTubeTheme
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class MainTab(@StringRes val label: Int, val icon: ImageVector) {
    HOME(R.string.nav_home, Icons.Rounded.Home),
    SHORTS(R.string.nav_shorts, Icons.Rounded.PlayCircleOutline),
    UPLOAD(R.string.nav_upload, Icons.Rounded.AddCircleOutline),
    SUBS(R.string.nav_subs, Icons.Rounded.Subscriptions),
    LIBRARY(R.string.nav_library, Icons.Rounded.VideoLibrary)
}

sealed interface OverlayRoute {
    data object Search : OverlayRoute
    data object Settings : OverlayRoute
    data object ProfileEditor : OverlayRoute
    data class Channel(val pubkey: String) : OverlayRoute
}

class MainActivity : ComponentActivity() {
    private val app: NosTubeApplication get() = application as NosTubeApplication
    private val _pendingDeepLink = MutableStateFlow<DeepLinkTarget?>(null)

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val target = DeepLinkParser.parse(incoming.dataString) ?: return
        _pendingDeepLink.value = target
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isTablet = resources.configuration.smallestScreenWidthDp >= 600
            val gridColumns = when {
                isTablet && windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded -> 3
                windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact -> 1
                else -> 2
            }

            val settingsFlow = remember { app.preferences.settings }
            val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = UserSettings())

            NosTubeTheme(
                themeMode = settings.themeMode,
                fontSizePreset = settings.fontSizePreset
            ) {
                NosTubeAppRoot(
                    app = app,
                    settings = settings,
                    isExpandedWidth = isTablet,
                    gridColumns = gridColumns,
                    pendingDeepLinkFlow = _pendingDeepLink.asStateFlow(),
                    onDeepLinkConsumed = { _pendingDeepLink.value = null },
                    onEnterPip = { enterVideoPipMode() },
                    onFullscreenChanged = { fs, forceOrientation -> applyFullscreenSystemBars(fs, forceOrientation) },
                    onShareVideo = { video -> shareVideo(video) }
                )
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = app.playerManager.uiState.value
        if (state.activeVideo != null && state.isPlaying && state.isExpanded) {
            enterVideoPipMode()
        }
    }

    private fun enterVideoPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun applyFullscreenSystemBars(fullscreen: Boolean, forceOrientation: Boolean = false) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            if (forceOrientation) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun shareVideo(video: VideoItem) {
        val shareText = "${video.title}\nhttps://nostu.be/v/${video.naddrOrNevent}"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.main_share_video)))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun NosTubeAppRoot(
    app: NosTubeApplication,
    settings: UserSettings,
    isExpandedWidth: Boolean,
    gridColumns: Int,
    pendingDeepLinkFlow: StateFlow<DeepLinkTarget?>,
    onDeepLinkConsumed: () -> Unit,
    onEnterPip: () -> Unit,
    onFullscreenChanged: (Boolean, Boolean) -> Unit,
    onShareVideo: (VideoItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val homeVideosFlow = remember(settings.hideNsfw) { app.videoRepository.observeHomeVideos(settings.hideNsfw) }
    val liveStreamsFlow = remember(settings.hideNsfw) { app.videoRepository.observeLiveStreams(settings.hideNsfw) }
    val shortsFlow = remember(settings.hideNsfw) { app.videoRepository.observeShorts(settings.hideNsfw) }
    val profilesFlow = remember { app.videoRepository.observeProfilesMap() }
    val watchHistoryFlow = remember { app.videoRepository.observeWatchHistory() }
    val subscribedListFlow = remember { app.videoRepository.observeSubscribedPubkeys() }
    val watchLaterIdsFlow = remember { app.videoRepository.observeWatchLaterIds() }
    val downloadsFlow = remember { app.offlineDownloadManager.observeDownloads() }
    val homeVideos by homeVideosFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val liveStreams by liveStreamsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val shorts by shortsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val profiles by profilesFlow.collectAsStateWithLifecycle(initialValue = emptyMap())
    val watchHistory by watchHistoryFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val subscribedList by subscribedListFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val watchLaterIds by watchLaterIdsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val likedVideoKeys by app.videoRepository.likedVideoKeys.collectAsStateWithLifecycle()
    val pendingZapVideoIds by app.videoRepository.pendingZapVideoIds.collectAsStateWithLifecycle()
    val zappedVideoIds by app.videoRepository.zappedVideoIds.collectAsStateWithLifecycle()
    val videoEngagement by app.videoRepository.videoEngagement.collectAsStateWithLifecycle()
    val downloads by downloadsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val relayStates by app.relayPool.relayStates.collectAsStateWithLifecycle()
    val activeBrowseSource by app.videoRepository.activeBrowseSource.collectAsStateWithLifecycle()
    val favoriteRelayUrls by app.videoRepository.favoriteRelayUrls.collectAsStateWithLifecycle()
    val nip51RelaySets by app.videoRepository.nip51RelaySets.collectAsStateWithLifecycle()
    val relaySetsLoading by app.videoRepository.relaySetsLoading.collectAsStateWithLifecycle()
    val trustDetails by app.trustScoreManager.details.collectAsStateWithLifecycle()
    val trustScoresLoaded by app.trustScoreManager.isLoaded.collectAsStateWithLifecycle()
    val mutedPubkeys by app.videoRepository.mutedPubkeys.collectAsStateWithLifecycle()
    val muteList by app.videoRepository.muteList.collectAsStateWithLifecycle()
    val ownNip65Relays by app.videoRepository.ownNip65Relays.collectAsStateWithLifecycle()
    val isRefreshing by app.videoRepository.isRefreshing.collectAsStateWithLifecycle()
    val account by app.signerManager.account.collectAsStateWithLifecycle()
    val playerState by app.playerManager.uiState.collectAsStateWithLifecycle()
    val deliveryOperations by app.deliveryManager.operations.collectAsStateWithLifecycle()
    val deliverySummary by app.deliveryManager.summary.collectAsStateWithLifecycle()
    val pendingDeepLink by pendingDeepLinkFlow.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.HOME) }
    var overlayRoute by remember { mutableStateOf<OverlayRoute?>(null) }
    var channelShortsViewer by remember { mutableStateOf<Pair<List<VideoItem>, Int>?>(null) }
    var justPublishedShort by remember { mutableStateOf<VideoItem?>(null) }
    // Pinning the new short is for the jump right after publishing; leaving the Shorts tab returns to the normal feed.
    LaunchedEffect(currentTab) { if (currentTab != MainTab.SHORTS) justPublishedShort = null }
    LaunchedEffect(pendingDeepLink) {
        val target = pendingDeepLink ?: return@LaunchedEffect
        onDeepLinkConsumed()
        when (target) {
            is DeepLinkTarget.Profile -> {
                app.playerManager.minimizePlayer()
                overlayRoute = OverlayRoute.Channel(target.pubkeyHex)
            }
            is DeepLinkTarget.Content -> {
                val resolved = app.videoRepository.resolveVideoEntity(target.entity)
                if (resolved != null) {
                    if (resolved.isShort) {
                        channelShortsViewer = listOf(resolved) to 0
                    } else {
                        channelShortsViewer = null
                        app.playerManager.playVideo(resolved, expand = true)
                    }
                }
            }
        }
    }
    var showShortsTrustWarning by remember { mutableStateOf(false) }
    var zapTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var zapCelebration by remember { mutableStateOf<ZapConfirmationEvent?>(null) }
    var commentsTargetVideo by remember { mutableStateOf<VideoItem?>(null) }
    var showDeliverySheet by remember { mutableStateOf(false) }
    LaunchedEffect(deliveryOperations.isEmpty()) {
        if (deliveryOperations.isEmpty()) showDeliverySheet = false
    }
    var barsVisible by remember { mutableStateOf(true) }

    // Native Android hide-on-scroll connection for Header + Bottom NavigationBar
    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -14f) barsVisible = false
                else if (available.y > 10f) barsVisible = true
                return Offset.Zero
            }
        }
    }

    // Auto-fullscreen whenever a phone rotates to Landscape while watching a video!
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var manualFullscreenRequest by remember { mutableStateOf(false) }

    LaunchedEffect(isLandscape, playerState.isExpanded) {
        if (playerState.isExpanded && !isExpandedWidth) {
            manualFullscreenRequest = false
            app.playerManager.setFullscreen(isLandscape)
        }
    }

    // Prevent Shorts, Clip Studio & Longform from ever playing simultaneously
    LaunchedEffect(currentTab) {
        barsVisible = true
        if (currentTab == MainTab.SHORTS || currentTab == MainTab.UPLOAD) {
            app.playerManager.pause()
        }
    }

    val subscribedSet = remember(subscribedList) { subscribedList.toSet() }
    val feedVideos = remember(homeVideos, liveStreams) { liveStreams + homeVideos }
    val watchLaterSet = remember(watchLaterIds) { watchLaterIds.toSet() }
    val downloadedIds = remember(downloads) { downloads.filter { it.status == "COMPLETED" }.map { it.videoId }.toSet() }
    val needVideoIndex = currentTab == MainTab.LIBRARY || commentsTargetVideo != null
    val allVideosMap = remember(needVideoIndex, feedVideos, shorts) {
        if (!needVideoIndex) emptyMap() else (feedVideos + shorts).associateBy { it.id }
    }
    val allVideosByCoord = remember(needVideoIndex, feedVideos, shorts) {
        if (!needVideoIndex) emptyMap() else (feedVideos + shorts).mapNotNull { v ->
            v.dTag?.let { d -> "${v.kind}:${v.pubkey}:$d" to v }
        }.toMap()
    }
    val uriHandler = LocalUriHandler.current
    val watchProgressMap = remember(watchHistory) {
        watchHistory.associate { h ->
            h.videoId to if (h.durationMs > 0L) (h.positionMs.toFloat() / h.durationMs.toFloat()) else 0f
        }
    }

    val amberLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val pubkey = data.getStringExtra("signature") ?: data.getStringExtra("result") ?: return@rememberLauncherForActivityResult
        val pkg = data.getStringExtra("package")
        app.signerManager.loginWithAmberResult(pubkey, pkg).onSuccess {
            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.main_signed_in_amber)) }
        }
    }

    LaunchedEffect(playerState.isFullscreen) {
        onFullscreenChanged(playerState.isFullscreen, manualFullscreenRequest)
    }

    // Native Android predictive back hierarchy:
    // Fullscreen -> Channel Shorts Viewer -> Minimize Watch -> Close Overlay -> Return to Home
    BackHandler(enabled = playerState.isFullscreen || channelShortsViewer != null || playerState.isExpanded || overlayRoute != null || currentTab != MainTab.HOME) {
        when {
            playerState.isFullscreen -> app.playerManager.setFullscreen(false)
            channelShortsViewer != null -> channelShortsViewer = null
            playerState.isExpanded -> app.playerManager.minimizePlayer()
            overlayRoute != null -> overlayRoute = null
            currentTab != MainTab.HOME -> currentTab = MainTab.HOME
        }
    }

    val onWatchLater: (VideoItem) -> Unit = { video ->
        val already = video.id in watchLaterSet
        scope.launch {
            app.videoRepository.toggleWatchLater(video.id, already)
            snackbarHostState.showSnackbar(context.getString(if (already) R.string.main_removed_watch_later else R.string.main_saved_watch_later))
        }
    }

    val onDownload: (VideoItem) -> Unit = { video ->
        app.offlineDownloadManager.startDownload(video)
        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.main_downloading, video.title)) }
    }

    val onLike: (VideoItem) -> Unit = { video ->
        scope.launch {
            val res = app.videoRepository.publishReaction(video)
            res.onFailure { snackbarHostState.showSnackbar(it.message ?: context.getString(R.string.main_sign_in_react)) }
        }
    }

    val openContextualShorts: (List<VideoItem>, Int) -> Unit = { contextualShorts, startIndex ->
        if (contextualShorts.isNotEmpty()) {
            app.playerManager.pause()
            channelShortsViewer = contextualShorts to startIndex.coerceIn(0, contextualShorts.lastIndex)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val mainContent: @Composable (Modifier) -> Unit = { contentMod ->
            Box(modifier = contentMod.fillMaxSize()) {
                when (val route = overlayRoute) {
                    is OverlayRoute.Search -> SearchScreen(
                        repository = app.videoRepository,
                        searchClient = app.searchClient,
                        trustScoreManager = app.trustScoreManager,
                        profiles = profiles,
                        nsfwFilterMode = settings.effectiveNsfwFilter,
                        blossomFallbackServers = settings.blossomServers.map { it.url },
                        onBack = { overlayRoute = null },
                        onVideoClick = { app.playerManager.playVideo(it, expand = true) },
                        onShortClick = openContextualShorts,
                        onChannelClick = { overlayRoute = OverlayRoute.Channel(it) },
                        onWatchLater = onWatchLater,
                        onDownload = onDownload,
                        onShare = onShareVideo
                    )

                    is OverlayRoute.Settings -> SettingsScreen(
                        account = account,
                        settings = settings,
                        relayStates = relayStates,
                        signerManager = app.signerManager,
                        preferences = app.preferences,
                        onLaunchAmberLogin = {
                            amberLauncher.launch(app.signerManager.buildAmberGetPublicKeyIntent())
                        },
                        onEditProfile = { overlayRoute = OverlayRoute.ProfileEditor },
                        onBack = { overlayRoute = null },
                        blossomProbe = { url -> app.blossomClient.isReachable(url) },
                        onRestoreRelays = { app.videoRepository.restoreRelaysFromOwnList() },
                        ownNip65Relays = ownNip65Relays,
                        onPublishNip65Relays = { relays -> app.videoRepository.publishOwnNip65RelayList(relays) },
                        onRestoreBlossomServers = { app.videoRepository.restoreBlossomServersFromOwnList() }
                    )

                    is OverlayRoute.ProfileEditor -> if (account.canSign && account.pubkeyHex != null) {
                        ProfileEditorScreen(
                            pubkey = account.pubkeyHex!!,
                            repository = app.videoRepository,
                            blossomClient = app.blossomClient,
                            signerManager = app.signerManager,
                            blossomServers = settings.blossomServers,
                            onBack = { overlayRoute = OverlayRoute.Settings },
                            onSaved = {
                                overlayRoute = OverlayRoute.Settings
                                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.profile_saved)) }
                            }
                        )
                    } else {
                        LaunchedEffect(account.canSign, account.pubkeyHex) { overlayRoute = OverlayRoute.Settings }
                    }

                    is OverlayRoute.Channel -> ChannelScreen(
                        pubkey = route.pubkey,
                        repository = app.videoRepository,
                        profiles = profiles,
                        trustDetails = trustDetails,
                        isSubscribed = route.pubkey in subscribedSet,
                        isMuted = route.pubkey in mutedPubkeys,
                        canMute = account.canSign && route.pubkey != account.pubkeyHex,
                        onBack = { overlayRoute = null },
                        onToggleSubscribe = {
                            scope.launch {
                                app.videoRepository.toggleSubscription(route.pubkey, route.pubkey in subscribedSet)
                            }
                        },
                        onSetMuted = { mute ->
                            scope.launch {
                                app.videoRepository.setAuthorMuted(route.pubkey, mute)
                                    .onSuccess { snackbarHostState.showSnackbar(context.getString(if (mute) R.string.main_muted else R.string.main_unmuted)) }
                                    .onFailure { snackbarHostState.showSnackbar(context.getString(R.string.main_mute_failed)) }
                            }
                        },
                        onVideoClick = { app.playerManager.playVideo(it, expand = true) },
                        onShortClick = openContextualShorts,
                        onChannelClick = { pk -> overlayRoute = OverlayRoute.Channel(pk) },
                        onWatchLater = onWatchLater,
                        onDownload = onDownload,
                        onShare = onShareVideo
                    )

                    null -> when (currentTab) {
                        MainTab.HOME -> {
                            val topHomeIds = remember(homeVideos) { homeVideos.take(6).map { it.id } }
                            LaunchedEffect(topHomeIds) {
                                if (homeVideos.isNotEmpty()) {
                                    app.videoRepository.prefetchEngagement(homeVideos.take(6))
                                }
                            }
                            HomeScreen(
                            videos = feedVideos,
                            profiles = profiles,
                            account = account,
                            subscribedPubkeys = subscribedSet,
                            watchProgressMap = watchProgressMap,
                            relays = settings.relays,
                            relayStates = relayStates,
                            activeBrowseSource = activeBrowseSource,
                            savedBrowseSources = settings.savedBrowseSources,
                            favoriteRelayUrls = favoriteRelayUrls,
                            nip51RelaySets = nip51RelaySets,
                            relaySetsLoading = relaySetsLoading,
                            onSelectBrowseSource = { source ->
                                app.videoRepository.selectBrowseSource(source)
                            },
                            onSaveBrowseSource = { source ->
                                scope.launch {
                                    app.preferences.saveBrowseSource(source)
                                    snackbarHostState.showSnackbar(context.getString(R.string.main_saved_source, source.title))
                                }
                            },
                            onRemoveSavedBrowseSource = { key ->
                                scope.launch {
                                    app.preferences.removeBrowseSource(key)
                                    snackbarHostState.showSnackbar(context.getString(R.string.main_removed_source))
                                }
                            },
                            onResolveRelaySet = { input ->
                                app.videoRepository.resolveRelaySet(input)
                            },
                            trustDetails = trustDetails,
                            trustScoresLoaded = trustScoresLoaded,
                            trustFilterEnabled = settings.trustFilterEnabled,
                            trustFilterWarningShown = settings.trustFilterWarningShown,
                            groupPerDayEnabled = settings.groupPerDayEnabled,
                            onSetTrustFilterEnabled = { enabled, markWarningShown ->
                                scope.launch {
                                    app.preferences.setTrustFilterEnabled(enabled, markWarningShown)
                                }
                            },
                            onSetGroupPerDayEnabled = { enabled ->
                                scope.launch {
                                    app.preferences.setGroupPerDayEnabled(enabled)
                                }
                            },
                            isRefreshing = isRefreshing,
                            gridColumns = gridColumns,
                            blurNsfwPreview = settings.effectiveNsfwFilter == be.nostu.android.core.nostr.NsfwFilterMode.WARNING,
                            barsVisible = barsVisible,
                            scrollConnection = scrollConnection,
                            onRefresh = { app.videoRepository.refreshActiveBrowseSource() },
                            onVideoClick = { app.playerManager.playVideo(it, expand = true) },
                            onChannelClick = { overlayRoute = OverlayRoute.Channel(it) },
                            onSearchClick = { overlayRoute = OverlayRoute.Search },
                            onSettingsClick = { overlayRoute = OverlayRoute.Settings },
                            onWatchLater = onWatchLater,
                            onDownload = onDownload,
                            onShare = onShareVideo
                        )
                        }

                        MainTab.SHORTS -> {
                            val shortsFilterResult = remember(
                                shorts,
                                settings.trustFilterEnabled,
                                trustScoresLoaded,
                                account.pubkeyHex,
                                subscribedSet,
                                trustDetails
                            ) {
                                FeedFilterPipeline.filterFeed(
                                    videos = shorts,
                                    groupPerDay = false,
                                    trustFilterEnabled = settings.trustFilterEnabled,
                                    trustScoresLoaded = trustScoresLoaded,
                                    currentUserPubkey = account.pubkeyHex,
                                    followedPubkeys = subscribedSet,
                                    trustDetails = trustDetails
                                )
                            }
                            // A just-published short goes first, even before the feed's relay subscription has picked it up.
                            val published = justPublishedShort
                            val shortsList = if (published == null) shortsFilterResult.videos
                            else listOf(published) + shortsFilterResult.videos.filterNot { it.id == published.id }
                            key(published?.id) {
                            ShortsScreen(
                                shorts = shortsList,
                                profiles = profiles,
                                subscribedPubkeys = subscribedSet,
                                likedVideoKeys = likedVideoKeys,
                                pendingZapVideoIds = pendingZapVideoIds,
                                zappedVideoIds = zappedVideoIds,
                                canLike = account.canSign,
                                isActive = !playerState.isExpanded && overlayRoute == null && channelShortsViewer == null,
                                trustHiddenCount = shortsFilterResult.trustHiddenCount,
                                activeSourceTitle = activeBrowseSource?.title,
                                onDisableTrustFilter = {
                                    if (settings.trustFilterEnabled && !settings.trustFilterWarningShown) {
                                        showShortsTrustWarning = true
                                    } else {
                                        scope.launch { app.preferences.setTrustFilterEnabled(false) }
                                    }
                                },
                                onResetSource = { app.videoRepository.selectBrowseSource(null) },
                                onBack = { currentTab = MainTab.HOME },
                                onChannelClick = { overlayRoute = OverlayRoute.Channel(it) },
                                onToggleSubscribe = { pk, sub ->
                                    scope.launch { app.videoRepository.toggleSubscription(pk, sub) }
                                },
                                onLike = onLike,
                                onZap = { zapTargetVideo = it },
                                onComments = { commentsTargetVideo = it },
                                onShare = onShareVideo,
                                onPrefetchEngagement = { app.videoRepository.prefetchEngagement(it) }
                            )
                            }
                        }

                        MainTab.UPLOAD -> ClipStudioScreen(
                            account = account,
                            blossomServers = settings.blossomServers,
                            blossomClient = app.blossomClient,
                            signerManager = app.signerManager,
                            videoRepository = app.videoRepository,
                            onOpenSettings = { overlayRoute = OverlayRoute.Settings },
                            onPublished = { video ->
                                justPublishedShort = video
                                currentTab = MainTab.SHORTS
                            },
                            onExit = { currentTab = MainTab.HOME }
                        )

                        MainTab.SUBS -> SubscriptionsScreen(
                            isLoggedIn = account.isLoggedIn,
                            subscribedPubkeys = subscribedList,
                            liveStreams = liveStreams,
                            repository = app.videoRepository,
                            profiles = profiles,
                            gridColumns = gridColumns,
                            watchProgressMap = watchProgressMap,
                            blurNsfwPreview = settings.effectiveNsfwFilter == be.nostu.android.core.nostr.NsfwFilterMode.WARNING,
                            groupPerDayEnabled = settings.groupPerDayEnabled,
                            onToggleGroupPerDay = { enabled ->
                                scope.launch { app.preferences.setGroupPerDayEnabled(enabled) }
                            },
                            onOpenSettings = { overlayRoute = OverlayRoute.Settings },
                            onVideoClick = { app.playerManager.playVideo(it, expand = true) },
                            onShortClick = openContextualShorts,
                            onChannelClick = { overlayRoute = OverlayRoute.Channel(it) },
                            onWatchLater = onWatchLater,
                            onDownload = onDownload,
                            onShare = onShareVideo
                        )

                        MainTab.LIBRARY -> LibraryScreen(
                            allVideosMap = allVideosMap,
                            profiles = profiles,
                            watchHistory = watchHistory,
                            watchLaterIds = watchLaterIds,
                            downloads = downloads,
                            onVideoClick = { app.playerManager.playVideo(it, expand = true) },
                            onShortClick = openContextualShorts,
                            onChannelClick = { overlayRoute = OverlayRoute.Channel(it) },
                            onWatchLater = onWatchLater,
                            onDownload = onDownload,
                            onDeleteDownload = { app.offlineDownloadManager.deleteDownload(it) },
                            onShare = onShareVideo,
                            expiringUploads = settings.ownUploads.filter { it.expiresAt > 0L },
                            onCleanExpired = {
                                scope.launch {
                                    val cleaned = runCatching {
                                        OwnUploadCleanup.cleanExpired(app.preferences, app.signerManager, force = true)
                                    }.getOrNull()
                                    snackbarHostState.showSnackbar(
                                        if (cleaned == null) context.getString(R.string.main_clean_failed)
                                        else context.getString(R.string.main_cleaned, cleaned)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        if (isExpandedWidth) {
            // Adaptive Tablet Shell: NavigationRail on the left
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail {
                    MainTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = overlayRoute == null && currentTab == tab,
                            onClick = {
                                overlayRoute = null
                                currentTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.label)) },
                            label = { Text(stringResource(tab.label)) }
                        )
                    }
                }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (playerState.activeVideo != null && !playerState.isExpanded) {
                            MiniPlayerBar(
                                state = playerState,
                                progressFlow = app.playerManager.progress,
                                creatorProfile = profiles[playerState.activeVideo?.creatorPubkey],
                                onExpand = { app.playerManager.expandPlayer() },
                                onTogglePlayPause = { app.playerManager.togglePlayPause() },
                                onDismiss = { app.playerManager.dismissPlayer() }
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { innerPadding ->
                    mainContent(Modifier.padding(innerPadding))
                }
            }
        } else {
            // Phone Shell: Zero redundant top insets, true fullscreen Shorts & Clip Studio, auto-hiding Bottom Bar on scroll!
            val isShortsFull = overlayRoute == null && currentTab == MainTab.SHORTS
            val isClipFull = overlayRoute == null && currentTab == MainTab.UPLOAD
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isShortsFull && !isClipFull) {
                        Column {
                            if (playerState.activeVideo != null && !playerState.isExpanded) {
                                MiniPlayerBar(
                                    state = playerState,
                                    progressFlow = app.playerManager.progress,
                                    creatorProfile = profiles[playerState.activeVideo?.creatorPubkey],
                                    onExpand = { app.playerManager.expandPlayer() },
                                    onTogglePlayPause = { app.playerManager.togglePlayPause() },
                                    onDismiss = { app.playerManager.dismissPlayer() }
                                )
                            }
                            AnimatedVisibility(
                                visible = overlayRoute == null && barsVisible,
                                enter = slideInVertically { it },
                                exit = slideOutVertically { it }
                            ) {
                                NavigationBar {
                                    MainTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = currentTab == tab,
                                            onClick = { currentTab = tab },
                                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.label)) },
                                            label = { Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    mainContent(if (isShortsFull || isClipFull) Modifier else Modifier.padding(innerPadding))
                }
            }
        }

        // Fullscreen User Shorts Viewer Overlay (opened from Channel, Subscriptions, Search, Library)
        channelShortsViewer?.let { (userShorts, startIndex) ->
            val liveUserShorts = remember(userShorts, videoEngagement) {
                userShorts.map { v ->
                    val eng = videoEngagement[v.id]
                    if (eng == null) v
                    else v.copy(
                        reactionCount = maxOf(v.reactionCount, eng.reactionCount),
                        zapTotalSats = maxOf(v.zapTotalSats, eng.zapTotalSats)
                    )
                }
            }
            ShortsScreen(
                shorts = liveUserShorts,
                profiles = profiles,
                subscribedPubkeys = subscribedSet,
                likedVideoKeys = likedVideoKeys,
                pendingZapVideoIds = pendingZapVideoIds,
                zappedVideoIds = zappedVideoIds,
                canLike = account.canSign,
                isActive = !playerState.isExpanded,
                initialPage = startIndex,
                onBack = { channelShortsViewer = null },
                onChannelClick = { pk ->
                    channelShortsViewer = null
                    overlayRoute = OverlayRoute.Channel(pk)
                },
                onToggleSubscribe = { pk, sub ->
                    scope.launch { app.videoRepository.toggleSubscription(pk, sub) }
                },
                onLike = onLike,
                onZap = { zapTargetVideo = it },
                onComments = { commentsTargetVideo = it },
                onShare = onShareVideo,
                onPrefetchEngagement = { app.videoRepository.prefetchEngagement(it) },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Expanded Full Watch Screen Overlay (smooth slide-up transition)
        AnimatedVisibility(
            visible = playerState.activeVideo != null && playerState.isExpanded,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val active = playerState.activeVideo
            if (active != null) {
                LaunchedEffect(active.id) {
                    app.videoRepository.prefetchEngagement(listOf(active))
                }
                val liveActive = remember(active, videoEngagement[active.id]) {
                    val eng = videoEngagement[active.id]
                    if (eng == null) active
                    else active.copy(
                        reactionCount = maxOf(active.reactionCount, eng.reactionCount),
                        zapTotalSats = maxOf(active.zapTotalSats, eng.zapTotalSats)
                    )
                }
                val livePlayerState = remember(playerState, liveActive) {
                    if (liveActive == playerState.activeVideo) playerState
                    else playerState.copy(activeVideo = liveActive)
                }
                val comments by remember(active.id) {
                    app.videoRepository.observeComments(active)
                }.collectAsStateWithLifecycle(initialValue = emptyList())
                val timelineZaps by remember(active.id) {
                    app.videoRepository.observeVideoZaps(active)
                }.collectAsStateWithLifecycle(initialValue = emptyList())

                val related = remember(active.id, feedVideos) {
                    feedVideos.filter { it.id != active.id }
                }

                WatchScreen(
                    exoPlayer = app.playerManager.exoPlayer,
                    state = livePlayerState,
                    progressFlow = app.playerManager.progress,
                    profiles = profiles,
                    trustDetails = trustDetails,
                    videosById = allVideosMap,
                    videosByCoord = allVideosByCoord,
                    relatedVideos = related,
                    timelineZaps = timelineZaps,
                    comments = comments,
                    viewerPubkey = account.pubkeyHex,
                    followedPubkeys = subscribedSet,
                    chatImages = settings.chatImages,
                    muteList = muteList,
                    liveChatManager = app.liveChatManager,
                    canComment = account.canSign,
                    isLiked = app.videoRepository.isVideoLiked(active, likedVideoKeys),
                    canLike = account.canSign,
                    isSubscribed = active.creatorPubkey in subscribedSet,
                    isWatchLater = active.id in watchLaterSet,
                    isDownloaded = active.id in downloadedIds,
                    isTablet = isExpandedWidth,
                    onTogglePlayPause = { app.playerManager.togglePlayPause() },
                    onSeekTo = { app.playerManager.seekTo(it) },
                    onSeekBy = { app.playerManager.seekBy(it) },
                    onSeekToLiveEdge = { app.playerManager.seekToLiveEdge() },
                    onMinimize = { app.playerManager.minimizePlayer() },
                    onToggleFullscreen = {
                        val nextFs = !playerState.isFullscreen
                        manualFullscreenRequest = nextFs
                        app.playerManager.setFullscreen(nextFs)
                    },
                    onEnterPip = onEnterPip,
                    onToggleCaptions = { app.playerManager.toggleCaptions() },
                    onSelectVariant = { app.playerManager.selectVariant(it) },
                    onSetSpeed = { app.playerManager.setPlaybackSpeed(it) },
                    onRetry = { app.playerManager.retry() },
                    onChannelClick = { pk ->
                        app.playerManager.minimizePlayer()
                        overlayRoute = OverlayRoute.Channel(pk)
                    },
                    onToggleSubscribe = {
                        scope.launch {
                            app.videoRepository.toggleSubscription(active.creatorPubkey, active.creatorPubkey in subscribedSet)
                        }
                    },
                    onLike = { onLike(active) },
                    onOpenZap = { zapTargetVideo = active },
                    onPostComment = { text, replyTo ->
                        scope.launch {
                            app.videoRepository.publishComment(active, text, replyTo)
                                .onSuccess {
                                    snackbarHostState.showSnackbar(context.getString(if (replyTo != null) R.string.main_reply_posted else R.string.main_comment_posted))
                                }
                                .onFailure { snackbarHostState.showSnackbar(it.message ?: context.getString(R.string.main_comment_failed)) }
                        }
                    },
                    onContentEntityClick = { entity ->
                        scope.launch {
                            val resolved = app.videoRepository.resolveVideoEntity(entity)
                            if (resolved != null) {
                                if (resolved.isShort) {
                                    openContextualShorts(listOf(resolved), 0)
                                } else {
                                    channelShortsViewer = null
                                    app.playerManager.playVideo(resolved, expand = true)
                                }
                            } else {
                                ignoringErrors { uriHandler.openUri("https://njump.me/${entity.rawBech32}") }
                            }
                        }
                    },
                    onRequestProfile = { pk -> app.videoRepository.enqueueProfileFetch(pk) },
                    onRequestSignIn = {
                        app.playerManager.minimizePlayer()
                        overlayRoute = OverlayRoute.Settings
                    },
                    onToggleWatchLater = { onWatchLater(active) },
                    onDownload = { onDownload(active) },
                    onShare = { onShareVideo(active) },
                    canDelete = account.canSign && account.pubkeyHex == active.pubkey && active.dTag != null && !active.isLive,
                    onDelete = { deleteBlobs ->
                        scope.launch {
                            app.videoRepository.deleteOwnVideo(active, deleteBlobs)
                                .onSuccess { summary ->
                                    app.playerManager.dismissPlayer()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.main_video_deleted, summary.blobsDeleted, summary.blobsRefused)
                                    )
                                }
                                .onFailure {
                                    snackbarHostState.showSnackbar(it.message ?: context.getString(R.string.main_video_delete_failed))
                                }
                        }
                    },
                    onSelectRelated = { app.playerManager.playVideo(it, expand = true) }
                )
            }
        }

        // Zap Modal Bottom Sheet
        zapTargetVideo?.let { target ->
            ZapBottomSheet(
                video = target,
                recipientProfile = profiles[target.creatorPubkey],
                zapManager = app.zapManager,
                signerManager = app.signerManager,
                nwcUri = settings.nwcUri,
                relayPool = app.relayPool,
                relays = settings.relays.map { it.url },
                resolveRelays = { app.videoRepository.resolveZapRequestRelays(target) },
                progressFlow = app.playerManager.progress,
                isPlayingVideo = playerState.activeVideo?.id == target.id,
                onZapInvoiceCreated = { bolt11, sats, usedRelays ->
                    app.videoRepository.watchForZapReceipt(
                        video = target,
                        expectedBolt11 = bolt11,
                        fallbackAmountSats = sats,
                        extraRelays = usedRelays,
                        onConfirmed = { confirmedSats ->
                            scope.launch {
                                zapCelebration = ZapConfirmationEvent(
                                    id = System.nanoTime(),
                                    videoId = target.id,
                                    amountSats = confirmedSats
                                )
                            }
                        }
                    )
                    scope.launch {
                        snackbarHostState.showSnackbar(context.resources.getQuantityString(R.plurals.main_zap_pending, sats.toInt(), sats))
                    }
                },
                onDismiss = { zapTargetVideo = null }
            )
        }

        // Comments Modal Bottom Sheet
        commentsTargetVideo?.let { target ->
            val comments by remember(target.id) {
                app.videoRepository.observeComments(target)
            }.collectAsStateWithLifecycle(initialValue = emptyList())

            CommentsBottomSheet(
                comments = comments,
                profiles = profiles,
                trustDetails = trustDetails,
                videosById = allVideosMap,
                videosByCoord = allVideosByCoord,
                viewerPubkey = account.pubkeyHex,
                hostPubkey = target.creatorPubkey,
                followedPubkeys = subscribedSet,
                chatImages = settings.chatImages,
                canComment = account.canSign,
                onPostComment = { text, replyTo ->
                    scope.launch {
                        app.videoRepository.publishComment(target, text, replyTo)
                            .onSuccess {
                                snackbarHostState.showSnackbar(context.getString(if (replyTo != null) R.string.main_reply_posted else R.string.main_comment_posted))
                            }
                            .onFailure { snackbarHostState.showSnackbar(it.message ?: context.getString(R.string.main_comment_failed)) }
                    }
                },
                onProfileClick = { pk ->
                    commentsTargetVideo = null
                    channelShortsViewer = null
                    app.playerManager.minimizePlayer()
                    overlayRoute = OverlayRoute.Channel(pk)
                },
                onContentEntityClick = { entity ->
                    scope.launch {
                        val resolved = app.videoRepository.resolveVideoEntity(entity)
                        if (resolved != null) {
                            commentsTargetVideo = null
                            if (resolved.isShort) {
                                openContextualShorts(listOf(resolved), 0)
                            } else {
                                channelShortsViewer = null
                                app.playerManager.playVideo(resolved, expand = true)
                            }
                        } else {
                            ignoringErrors { uriHandler.openUri("https://njump.me/${entity.rawBech32}") }
                        }
                    }
                },
                onRequestProfile = { pk -> app.videoRepository.enqueueProfileFetch(pk) },
                onRequestSignIn = {
                    commentsTargetVideo = null
                    app.playerManager.minimizePlayer()
                    overlayRoute = OverlayRoute.Settings
                },
                onDismiss = { commentsTargetVideo = null }
            )
        }

        if (showShortsTrustWarning) {
            TrustFilterWarningDialog(
                onKeepEnabled = { showShortsTrustWarning = false },
                onDisableAnyway = {
                    showShortsTrustWarning = false
                    scope.launch { app.preferences.setTrustFilterEnabled(false, markWarningShown = true) }
                }
            )
        }

        if (showDeliverySheet && deliveryOperations.isNotEmpty()) {
            OutgoingDeliverySheet(
                operations = deliveryOperations,
                summary = deliverySummary,
                onRetry = { key -> app.deliveryManager.retry(key) },
                onDismissOperation = { key -> app.deliveryManager.dismiss(key) },
                onDismissConfirmed = { app.deliveryManager.dismissConfirmed() },
                onClose = { showDeliverySheet = false }
            )
        }

        if (!playerState.isFullscreen && !deliverySummary.isEmpty) {
            OutgoingDeliveryPill(
                summary = deliverySummary,
                onClick = { showDeliverySheet = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 60.dp, end = 14.dp)
            )
        }

        // Full-screen electric gold Zap celebration when a real kind-9735 receipt confirms
        ZapCelebrationOverlay(
            event = zapCelebration,
            onFinished = { finishedId ->
                if (zapCelebration?.id == finishedId) zapCelebration = null
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
