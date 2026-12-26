package be.nostu.android.ui.screens

import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.FeedFilterPipeline
import be.nostu.android.core.nostr.MixedFeedLayout
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.mixedFeedItems
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.ui.theme.NostubeVioletBright
import be.nostu.android.ui.theme.ProjectionVermilion

private const val ACTIVE_CREATOR_WINDOW_SEC = 30L * 24L * 3600L // 30 days
private const val FRESH_POST_WINDOW_SEC = 48L * 3600L // 48 hours

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    isLoggedIn: Boolean,
    subscribedPubkeys: List<String>,
    liveStreams: List<VideoItem> = emptyList(),
    repository: VideoRepository,
    profiles: Map<String, ProfileMetadata>,
    gridColumns: Int = 1,
    watchProgressMap: Map<String, Float> = emptyMap(),
    blurNsfwPreview: Boolean = false,
    groupPerDayEnabled: Boolean = true,
    onToggleGroupPerDay: ((Boolean) -> Unit)? = null,
    onOpenSettings: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (List<VideoItem>, Int) -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val rawSubVideos by remember(subscribedPubkeys) {
        repository.observeVideosByAuthors(subscribedPubkeys)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val subscribedSet = remember(subscribedPubkeys) { subscribedPubkeys.toSet() }
    val subLiveStreams = remember(liveStreams, subscribedSet) {
        liveStreams.filter { it.creatorPubkey in subscribedSet }
    }
    val liveByHost = remember(subLiveStreams) {
        subLiveStreams.associateBy { it.creatorPubkey }
    }

    var selectedCreatorPubkey by remember { mutableStateOf<String?>(null) }

    // Map each creator to their newest post timestamp
    val latestPostByAuthor = remember(rawSubVideos) {
        val map = HashMap<String, Long>()
        for (v in rawSubVideos) {
            val prev = map[v.pubkey]
            if (prev == null || v.publishedAt > prev) {
                map[v.pubkey] = v.publishedAt
            }
        }
        map
    }

    // Stories-style avatar strip:
    // Currently live creators first, then sorted by newest post (hiding creators inactive >30 days unless live)
    val nowSec = remember(rawSubVideos.size, subLiveStreams.size) { System.currentTimeMillis() / 1000L }
    val activeCreators = remember(subscribedPubkeys, latestPostByAuthor, liveByHost, nowSec) {
        val cutoff = nowSec - ACTIVE_CREATOR_WINDOW_SEC
        val recentOrLive = subscribedPubkeys
            .filter { it in liveByHost || (latestPostByAuthor[it] ?: 0L) >= cutoff }
            .sortedWith(
                compareByDescending<String> { it in liveByHost }
                    .thenByDescending { latestPostByAuthor[it] ?: 0L }
            )
        when {
            recentOrLive.isNotEmpty() -> recentOrLive
            latestPostByAuthor.isNotEmpty() -> subscribedPubkeys
                .filter { latestPostByAuthor.containsKey(it) }
                .sortedByDescending { latestPostByAuthor[it] ?: 0L }
            else -> subscribedPubkeys
        }
    }

    // Clear selection if the selected creator is no longer subscribed
    val effectiveSelectedCreator = selectedCreatorPubkey?.takeIf { it in subscribedPubkeys }

    // Observe the selected creator's FULL Room list directly (without the global LIMIT 100 of observeByAuthors)
    // AND hydrate their older videos/shorts from relays in the background via fetchChannel().
    val selectedCreatorVideos by remember(effectiveSelectedCreator) {
        if (effectiveSelectedCreator != null) {
            repository.observeVideosByAuthor(effectiveSelectedCreator)
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    LaunchedEffect(effectiveSelectedCreator) {
        if (effectiveSelectedCreator != null) {
            repository.fetchAuthorVideos(effectiveSelectedCreator)
        }
    }

    val creatorLoading by remember(effectiveSelectedCreator) {
        if (effectiveSelectedCreator != null) repository.observeAuthorLoading(effectiveSelectedCreator)
        else kotlinx.coroutines.flow.MutableStateFlow(false)
    }.collectAsStateWithLifecycle()

    val subVideos = remember(rawSubVideos, subLiveStreams, selectedCreatorVideos, groupPerDayEnabled, effectiveSelectedCreator) {
        if (effectiveSelectedCreator != null) {
            // Merge cached subscription hits immediately with the full per-author stream as it arrives
            val byId = LinkedHashMap<String, VideoItem>()
            subLiveStreams.forEach { if (it.creatorPubkey == effectiveSelectedCreator) byId[it.id] = it }
            selectedCreatorVideos.forEach { byId[it.id] = it }
            rawSubVideos.forEach { if (it.pubkey == effectiveSelectedCreator) byId.putIfAbsent(it.id, it) }
            byId.values.sortedWith(
                compareByDescending<VideoItem> { it.isLive }.thenByDescending { it.publishedAt }
            )
        } else {
            FeedFilterPipeline.applyDailyGrouping(subLiveStreams + rawSubVideos, groupPerDayEnabled)
        }
    }

    val shortColumns = if (gridColumns > 1) 4 else 2
    val mixedPlan = remember(subVideos, gridColumns, shortColumns) {
        MixedFeedLayout.buildMixedPlan(
            videos = subVideos,
            wideColumns = gridColumns,
            shortColumns = shortColumns,
            wideRowsPerBlock = 2,
            shortRowsPerBlock = 2
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.subs_title)) },
            actions = {
                if (onToggleGroupPerDay != null && effectiveSelectedCreator == null) {
                    FilterChip(
                        selected = groupPerDayEnabled,
                        onClick = { onToggleGroupPerDay(!groupPerDayEnabled) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(if (groupPerDayEnabled) stringResource(R.string.subs_per_day) else stringResource(R.string.subs_all)) },
                        shape = RoundedCornerShape(16.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = NostubeViolet,
                            selectedLabelColor = Color.White,
                            selectedLeadingIconColor = Color.White
                        ),
                        border = null,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                }
            }
        )

        if (!isLoggedIn) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.subs_sign_in), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.subs_connect_account),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenSettings) {
                    Text(stringResource(R.string.subs_open_settings))
                }
            }
        } else if (subscribedPubkeys.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.subs_follow_creators), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.subs_follow_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // Stories-style active creator strip sorted by newest upload (capped to last 30 days)
            val freshCutoff = nowSec - FRESH_POST_WINDOW_SEC
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(activeCreators, key = { it }) { pk ->
                    val profile = profiles[pk]
                    val displayName = profile?.bestName ?: Nip19.shortNpub(pk)
                    val isSelected = effectiveSelectedCreator == pk
                    val isLive = pk in liveByHost
                    val isFresh = (latestPostByAuthor[pk] ?: 0L) >= freshCutoff
                    val dimmed = effectiveSelectedCreator != null && !isSelected

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(66.dp)
                            .alpha(if (dimmed) 0.48f else 1f)
                            .clickable {
                                selectedCreatorPubkey = if (isSelected) null else pk
                            }
                    ) {
                        val ringModifier = when {
                            isLive -> Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .border(2.5.dp, ProjectionVermilion, CircleShape)
                                .padding(3.dp)
                            isSelected -> Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .border(2.5.dp, NostubeViolet, CircleShape)
                                .padding(3.dp)
                            isFresh -> Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 2.dp,
                                    brush = Brush.linearGradient(
                                        listOf(NostubeVioletBright, NostubeViolet, ProjectionVermilion)
                                    ),
                                    shape = CircleShape
                                )
                                .padding(3.dp)
                            else -> Modifier
                                .size(58.dp)
                                .padding(3.dp)
                        }
                        Box(contentAlignment = Alignment.BottomCenter) {
                            Box(modifier = ringModifier, contentAlignment = Alignment.Center) {
                                CreatorAvatar(
                                    pictureUrl = profile?.picture,
                                    name = displayName,
                                    size = 52.dp
                                )
                            }
                            if (isLive) {
                                Text(
                                    text = stringResource(R.string.live_badge),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(ProjectionVermilion)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (isSelected) NostubeViolet else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (subVideos.isEmpty()) {
                    item {
                        if (effectiveSelectedCreator != null && creatorLoading) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.channel_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Text(
                                text = if (effectiveSelectedCreator != null) {
                                    stringResource(R.string.subs_no_creator_videos)
                                } else {
                                    stringResource(R.string.subs_no_followed_videos)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    }
                } else {
                    mixedFeedItems(
                        plan = mixedPlan,
                        profiles = profiles,
                        shortColumns = shortColumns,
                        watchProgressMap = watchProgressMap,
                        showAuthor = effectiveSelectedCreator == null,
                        blurNsfwPreview = blurNsfwPreview,
                        onVideoClick = onVideoClick,
                        onShortClick = onShortClick,
                        onChannelClick = onChannelClick,
                        onWatchLater = onWatchLater,
                        onDownload = onDownload,
                        onShare = onShare
                    )
                    if (effectiveSelectedCreator != null && creatorLoading) {
                        item(key = "creator_loading_more") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.channel_loading),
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
