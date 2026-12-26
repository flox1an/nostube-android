package be.nostu.android.ui.screens

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BrowseSource
import be.nostu.android.core.nostr.FeedFilterPipeline
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.RelayBrowsing
import be.nostu.android.core.nostr.RelayConfig
import be.nostu.android.core.nostr.RelayConnectionState
import be.nostu.android.core.nostr.TrustScoreDetail
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.FeedFiltersBottomSheet
import be.nostu.android.ui.components.RelayBrowseStatusStrip
import be.nostu.android.ui.components.RelaySourcePickerSheet
import be.nostu.android.ui.components.TrustFilterWarningDialog
import be.nostu.android.ui.components.VideoCardSkeleton
import be.nostu.android.ui.components.VideoFeedItem
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.ui.theme.NostubeVioletBright
import be.nostu.android.ui.theme.NostubeVioletDeep
import be.nostu.android.ui.theme.RelayAmber
import be.nostu.android.ui.theme.RelayEmerald
import be.nostu.android.ui.theme.TabularNumeralStyle

private val HOME_CATEGORIES = listOf(
    "All",
    "Bitcoin",
    "Nostr",
    "Tech",
    "Music",
    "Podcast",
    "Gaming"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    videos: List<VideoItem>,
    profiles: Map<String, ProfileMetadata>,
    account: AccountState,
    subscribedPubkeys: Set<String>,
    watchProgressMap: Map<String, Float>,
    relays: List<RelayConfig>,
    relayStates: Map<String, RelayConnectionState>,
    activeBrowseSource: BrowseSource?,
    savedBrowseSources: List<BrowseSource>,
    favoriteRelayUrls: List<String>,
    nip51RelaySets: List<BrowseSource>,
    relaySetsLoading: Boolean,
    onSelectBrowseSource: (BrowseSource?) -> Unit,
    onSaveBrowseSource: (BrowseSource) -> Unit,
    onRemoveSavedBrowseSource: (String) -> Unit,
    onResolveRelaySet: suspend (String) -> Result<BrowseSource>,
    trustDetails: Map<String, TrustScoreDetail>,
    trustScoresLoaded: Boolean,
    trustFilterEnabled: Boolean,
    trustFilterWarningShown: Boolean,
    groupPerDayEnabled: Boolean,
    onSetTrustFilterEnabled: (Boolean, Boolean) -> Unit,
    onSetGroupPerDayEnabled: (Boolean) -> Unit,
    isRefreshing: Boolean,
    gridColumns: Int,
    blurNsfwPreview: Boolean = false,
    barsVisible: Boolean,
    scrollConnection: NestedScrollConnection,
    onRefresh: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (String) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf("All") }
    var showRelayPicker by remember { mutableStateOf(false) }
    var showFiltersSheet by remember { mutableStateOf(false) }
    var showTrustWarning by remember { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }
    val myProfile = account.pubkeyHex?.let { profiles[it] }

    val categoryVideos = remember(videos, selectedCategory) {
        when (selectedCategory) {
            "All" -> videos
            else -> {
                val needle = selectedCategory.lowercase()
                videos.filter { video ->
                    video.hashtags.any { it.contains(needle) } ||
                        video.title.lowercase().contains(needle) ||
                        video.description.lowercase().contains(needle)
                }
            }
        }
    }

    val filterResult = remember(
        categoryVideos,
        groupPerDayEnabled,
        trustFilterEnabled,
        trustScoresLoaded,
        account.pubkeyHex,
        subscribedPubkeys,
        trustDetails
    ) {
        FeedFilterPipeline.filterFeed(
            videos = categoryVideos,
            groupPerDay = groupPerDayEnabled,
            trustFilterEnabled = trustFilterEnabled,
            trustScoresLoaded = trustScoresLoaded,
            currentUserPubkey = account.pubkeyHex,
            followedPubkeys = subscribedPubkeys,
            trustDetails = trustDetails
        )
    }
    val filteredVideos = filterResult.videos
    val activeFilterCount = (if (groupPerDayEnabled) 1 else 0) + (if (trustFilterEnabled) 1 else 0)

    val readRelayUrls = remember(relays) { relays.filter { it.read }.map { it.url.trimEnd('/') }.toSet() }
    val connectedCount = readRelayUrls.count { relayStates[it] == RelayConnectionState.CONNECTED }
    val totalRelays = readRelayUrls.size

    val requestToggleTrust: () -> Unit = {
        if (trustFilterEnabled && !trustFilterWarningShown) {
            showTrustWarning = true
        } else {
            onSetTrustFilterEnabled(!trustFilterEnabled, false)
        }
    }

    val activeSourceSaved = remember(activeBrowseSource, savedBrowseSources) {
        val currentKey = activeBrowseSource?.let { RelayBrowsing.sourceKey(it) } ?: return@remember false
        savedBrowseSources.any { RelayBrowsing.sourceKey(it) == currentKey }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .nestedScroll(scrollConnection)
    ) {
        // Auto-hiding header + filter/category bar + active source strip:
        // collapses completely on downward scroll for unobstructed mobile browsing.
        AnimatedVisibility(
            visible = barsVisible,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Authentic nostube.svg violet gradient circle + white play mark
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(NostubeVioletBright, NostubeViolet, NostubeVioletDeep)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "nostube",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.6).sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Spacer(Modifier.weight(1f))

                    // Compact live relay source pill — tap to switch relays or open a NIP-51 relay set
                    val hasCustomSource = activeBrowseSource != null
                    val pillLabel = activeBrowseSource?.title ?: "$connectedCount/$totalRelays"
                    Row(
                        modifier = Modifier
                            .widthIn(max = 136.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (hasCustomSource) NostubeViolet else MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { showRelayPicker = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (hasCustomSource) {
                            Icon(
                                imageVector = if (activeBrowseSource.isRelaySet) Icons.Rounded.Layers else Icons.Rounded.Wifi,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (connectedCount > 0) RelayEmerald else RelayAmber)
                            )
                        }
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                            color = if (hasCustomSource) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = onSearchClick, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.home_search_videos))
                    }

                    // Logged-in avatar with Nostube Violet ring (tap for My Profile & Settings)
                    Box {
                        IconButton(onClick = { showAccountMenu = true }, modifier = Modifier.size(44.dp)) {
                            if (account.isLoggedIn && account.pubkeyHex != null) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .border(2.dp, NostubeViolet, CircleShape)
                                        .padding(1.dp)
                                ) {
                                    CreatorAvatar(
                                        pictureUrl = myProfile?.picture,
                                        name = myProfile?.bestName ?: Nip19.shortNpub(account.pubkeyHex),
                                        size = 28.dp
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = stringResource(R.string.home_account_settings),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showAccountMenu,
                            onDismissRequest = { showAccountMenu = false }
                        ) {
                            if (account.isLoggedIn && account.pubkeyHex != null) {
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = myProfile?.bestName ?: Nip19.shortNpub(account.pubkeyHex),
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = stringResource(R.string.home_signed_in_channel),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = NostubeViolet
                                            )
                                        }
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Person, null) },
                                    onClick = {
                                        showAccountMenu = false
                                        onChannelClick(account.pubkeyHex)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (account.isLoggedIn) stringResource(R.string.home_settings_relays) else stringResource(R.string.home_sign_in_settings)) },
                                leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                onClick = {
                                    showAccountMenu = false
                                    onSettingsClick()
                                }
                            )
                        }
                    }
                }

                // Combined Filters chip + Category filter chips in one horizontal row (zero extra vertical bloat)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "feed_filters_chip") {
                        val trustOffAlert = !trustFilterEnabled
                        FilterChip(
                            selected = activeFilterCount > 0 && !trustOffAlert,
                            onClick = { showFiltersSheet = true },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = stringResource(R.string.home_feed_filters),
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(stringResource(R.string.home_filters))
                                    if (activeFilterCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (trustOffAlert) MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                                                    else Color.White.copy(alpha = 0.22f)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = activeFilterCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                                color = if (trustOffAlert) MaterialTheme.colorScheme.error else Color.White
                                            )
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = if (trustOffAlert) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                labelColor = if (trustOffAlert) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                iconColor = if (trustOffAlert) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                selectedContainerColor = NostubeViolet.copy(alpha = 0.85f),
                                selectedLabelColor = Color.White,
                                selectedLeadingIconColor = Color.White
                            ),
                            border = null
                        )
                    }

                    items(HOME_CATEGORIES, key = { "cat:$it" }) { category ->
                        val selected = selectedCategory == category
                        FilterChip(
                            selected = selected,
                            onClick = { selectedCategory = category },
                            label = { Text(stringResource(when (category) { "All" -> R.string.home_all; "Bitcoin" -> R.string.home_bitcoin; "Nostr" -> R.string.home_nostr; "Tech" -> R.string.home_tech; "Music" -> R.string.home_music; "Podcast" -> R.string.home_podcast; else -> R.string.home_gaming })) },
                            shape = RoundedCornerShape(18.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = NostubeViolet,
                                selectedLabelColor = Color.White
                            ),
                            border = null
                        )
                    }
                }

                // Slim collapsible active-source strip (only visible when browsing a custom relay or set)
                if (activeBrowseSource != null) {
                    RelayBrowseStatusStrip(
                        source = activeBrowseSource,
                        isSaved = activeSourceSaved,
                        profiles = profiles,
                        onSaveSource = onSaveBrowseSource,
                        onRemoveSavedSource = onRemoveSavedBrowseSource,
                        onResetToMyFeed = { onSelectBrowseSource(null) }
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f)
        ) {
            val isLoadingInitial = (videos.isEmpty() && isRefreshing) ||
                (trustFilterEnabled && !trustScoresLoaded && filteredVideos.isEmpty())

            when {
                isLoadingInitial -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(
                            horizontal = if (gridColumns > 1) 12.dp else 0.dp,
                            vertical = 4.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(6) { VideoCardSkeleton() }
                    }
                }

                filteredVideos.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = when {
                                filterResult.trustHiddenCount > 0 && trustFilterEnabled ->
                                    pluralStringResource(R.plurals.home_hidden_videos, filterResult.trustHiddenCount, filterResult.trustHiddenCount)
                                activeBrowseSource != null ->
                                    stringResource(R.string.home_no_source_videos, activeBrowseSource.title)
                                else ->
                                    stringResource(R.string.home_no_category_videos, stringResource(when (selectedCategory) {
                                        "All" -> R.string.home_all
                                        "Bitcoin" -> R.string.home_bitcoin
                                        "Nostr" -> R.string.home_nostr
                                        "Tech" -> R.string.home_tech
                                        "Music" -> R.string.home_music
                                        "Podcast" -> R.string.home_podcast
                                        else -> R.string.home_gaming
                                    }))
                            },
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = when {
                                filterResult.trustHiddenCount > 0 && trustFilterEnabled ->
                                    stringResource(R.string.home_hidden_hint)
                                else ->
                                    stringResource(R.string.home_refresh_hint)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (trustFilterEnabled && filterResult.trustHiddenCount > 0) {
                                OutlinedButton(onClick = requestToggleTrust) {
                                    Text(stringResource(R.string.home_show_all_videos))
                                }
                            }
                            if (activeBrowseSource != null) {
                                OutlinedButton(onClick = { onSelectBrowseSource(null) }) {
                                    Text(stringResource(R.string.home_back_feed))
                                }
                            }
                            if (selectedCategory != "All") {
                                Button(onClick = { selectedCategory = "All" }) {
                                    Text(stringResource(R.string.home_show_categories))
                                }
                            } else {
                                Button(onClick = onRefresh) {
                                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.home_refresh_relays))
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(
                            start = if (gridColumns > 1) 12.dp else 0.dp,
                            end = if (gridColumns > 1) 12.dp else 0.dp,
                            top = 4.dp,
                            bottom = 84.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = filteredVideos,
                            key = { it.id },
                            contentType = { "video_card" }
                        ) { video ->
                            VideoFeedItem(
                                video = video,
                                profile = profiles[video.creatorPubkey],
                                watchProgressFraction = watchProgressMap[video.id] ?: 0f,
                                isGridItem = gridColumns > 1,
                                blurNsfwPreview = blurNsfwPreview,
                                onClick = { onVideoClick(video) },
                                onChannelClick = onChannelClick,
                                onWatchLater = { onWatchLater(video) },
                                onDownload = { onDownload(video) },
                                onShare = { onShare(video) }
                            )
                        }
                        if (isRefreshing) {
                            item(key = "home_loading", span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = stringResource(R.string.home_loading_more),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        FeedFiltersBottomSheet(
            groupPerDayEnabled = groupPerDayEnabled,
            groupedHiddenCount = filterResult.groupedHiddenCount,
            trustFilterEnabled = trustFilterEnabled,
            trustHiddenCount = filterResult.trustHiddenCount,
            onToggleGroupPerDay = onSetGroupPerDayEnabled,
            onToggleTrustFilter = requestToggleTrust,
            onDismiss = { showFiltersSheet = false }
        )
    }

    if (showTrustWarning) {
        TrustFilterWarningDialog(
            onKeepEnabled = { showTrustWarning = false },
            onDisableAnyway = {
                showTrustWarning = false
                onSetTrustFilterEnabled(false, true)
            }
        )
    }

    if (showRelayPicker) {
        RelaySourcePickerSheet(
            isLoggedIn = account.isLoggedIn,
            activeSource = activeBrowseSource,
            configuredRelays = relays,
            relayStates = relayStates,
            savedSources = savedBrowseSources,
            favoriteRelayUrls = favoriteRelayUrls,
            nip51RelaySets = nip51RelaySets,
            relaySetsLoading = relaySetsLoading,
            profiles = profiles,
            onSelectSource = onSelectBrowseSource,
            onSaveSource = onSaveBrowseSource,
            onRemoveSavedSource = onRemoveSavedBrowseSource,
            onResolveRelaySet = onResolveRelaySet,
            onOpenSettings = onSettingsClick,
            onDismiss = { showRelayPicker = false }
        )
    }
}
