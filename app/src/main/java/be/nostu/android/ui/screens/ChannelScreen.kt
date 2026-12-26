package be.nostu.android.ui.screens

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.MixedFeedLayout
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.TrustScoreDetail
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.repository.ChannelExtras
import be.nostu.android.data.repository.ChannelPlaylist
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.NosTubeScrollableTabRow
import be.nostu.android.ui.components.NosTubeTab
import be.nostu.android.ui.components.NosTubeTabRow
import be.nostu.android.ui.components.TrustBadge
import be.nostu.android.ui.components.VideoFeedItem
import be.nostu.android.ui.components.mixedFeedItems
import be.nostu.android.ui.theme.ProjectionVermilion
import coil3.compose.AsyncImage

private enum class ChannelTab { VIDEOS, SHORTS, PLAYLISTS, LIKED, FOLLOWING }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    pubkey: String,
    repository: VideoRepository,
    profiles: Map<String, ProfileMetadata>,
    trustDetails: Map<String, TrustScoreDetail> = emptyMap(),
    isSubscribed: Boolean,
    isMuted: Boolean,
    canMute: Boolean,
    onBack: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onSetMuted: (Boolean) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (List<VideoItem>, Int) -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(pubkey) {
        repository.fetchChannel(pubkey)
    }

    val allChannelVideos by remember(pubkey) {
        repository.observeVideosByAuthor(pubkey)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val extras by remember(pubkey) {
        repository.observeChannelExtras(pubkey)
    }.collectAsStateWithLifecycle(initialValue = ChannelExtras())

    val liveStream by remember(pubkey) {
        repository.observeChannelLiveStream(pubkey)
    }.collectAsStateWithLifecycle(initialValue = null)

    val profile = profiles[pubkey]
    val longVideos = remember(allChannelVideos) { allChannelVideos.filter { !it.isShort } }
    val shorts = remember(allChannelVideos) { allChannelVideos.filter { it.isShort } }

    // Only show tabs that actually contain items
    val videosTab = stringResource(R.string.channel_tab_videos, longVideos.size)
    val shortsTab = stringResource(R.string.channel_tab_shorts, shorts.size)
    val playlistsTab = stringResource(R.string.channel_tab_playlists, extras.playlists.size)
    val likedTab = stringResource(R.string.channel_tab_liked, extras.likedVideos.size)
    val followingTab = stringResource(R.string.channel_tab_following, extras.followingPubkeys.size)
    val availableTabs = buildList {
        if (longVideos.isNotEmpty()) add(ChannelTab.VIDEOS to videosTab)
        if (shorts.isNotEmpty()) add(ChannelTab.SHORTS to shortsTab)
        if (extras.playlists.isNotEmpty()) add(ChannelTab.PLAYLISTS to playlistsTab)
        if (extras.likedVideos.isNotEmpty()) add(ChannelTab.LIKED to likedTab)
        if (extras.followingPubkeys.isNotEmpty()) add(ChannelTab.FOLLOWING to followingTab)
    }

    var selectedTab by remember(pubkey) { mutableStateOf<ChannelTab?>(null) }
    var openedPlaylistId by remember(pubkey) { mutableStateOf<String?>(null) }
    val activeTab = selectedTab?.takeIf { t -> availableTabs.any { it.first == t } } ?: availableTabs.firstOrNull()?.first

    val videosCount = pluralStringResource(R.plurals.channel_videos_count, longVideos.size, longVideos.size)
    val shortsCount = pluralStringResource(R.plurals.channel_shorts_count, shorts.size, shorts.size)
    val playlistsCount = pluralStringResource(R.plurals.channel_playlists_count, extras.playlists.size, extras.playlists.size)
    val followingCount = stringResource(R.string.channel_following_count, extras.followingPubkeys.size)
    val statsLine = buildList {
        if (longVideos.isNotEmpty()) add(videosCount)
        if (shorts.isNotEmpty()) add(shortsCount)
        if (extras.playlists.isNotEmpty()) add(playlistsCount)
        if (extras.followingPubkeys.isNotEmpty()) add(followingCount)
    }.joinToString(" · ")

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = profile?.bestName ?: Nip19.shortNpub(pubkey),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.channel_back))
                }
            },
            actions = {
                if (canMute) {
                    var menuOpen by remember { mutableStateOf(false) }
                    var confirmMute by remember { mutableStateOf(false) }
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.channel_more_actions))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (isMuted) R.string.channel_unmute else R.string.channel_mute)) },
                            leadingIcon = {
                                Icon(if (isMuted) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null)
                            },
                            onClick = {
                                menuOpen = false
                                if (isMuted) onSetMuted(false) else confirmMute = true
                            }
                        )
                    }
                    if (confirmMute) {
                        val name = profile?.bestName ?: Nip19.shortNpub(pubkey)
                        AlertDialog(
                            onDismissRequest = { confirmMute = false },
                            title = { Text(stringResource(R.string.channel_mute_title, name)) },
                            text = { Text(stringResource(R.string.channel_mute_body)) },
                            confirmButton = {
                                TextButton(onClick = { confirmMute = false; onSetMuted(true) }) {
                                    Text(stringResource(R.string.channel_mute), color = MaterialTheme.colorScheme.error)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmMute = false }) { Text(stringResource(R.string.channel_cancel)) }
                            }
                        )
                    }
                }
            }
        )

        LazyColumn(
            contentPadding = PaddingValues(bottom = 96.dp),
            modifier = Modifier.weight(1f)
        ) {
            item {
                // Banner (collapsed completely when absent or if the image fails to load)
                val bannerUrl = profile?.banner?.takeIf { it.isNotBlank() }
                var bannerFailed by remember(bannerUrl) { mutableStateOf(false) }
                if (bannerUrl != null && !bannerFailed) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(116.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        AsyncImage(
                            model = bannerUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            onError = { bannerFailed = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Channel header
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CreatorAvatar(
                            pictureUrl = profile?.picture,
                            name = profile?.bestName ?: Nip19.shortNpub(pubkey),
                            size = 64.dp
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = profile?.bestName ?: Nip19.shortNpub(pubkey),
                                    style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                TrustBadge(detail = trustDetails[pubkey])
                            }
                            Text(
                                text = profile?.nip05 ?: Nip19.shortNpub(pubkey),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (statsLine.isNotEmpty()) {
                                Text(
                                    text = statsLine,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!profile?.about.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = profile.about.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isMuted) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.channel_muted_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onSetMuted(false) }) { Text(stringResource(R.string.channel_unmute)) }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onToggleSubscribe,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSubscribed) MaterialTheme.colorScheme.surfaceContainerHigh else ProjectionVermilion,
                            contentColor = if (isSubscribed) MaterialTheme.colorScheme.onSurface else Color.White
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isSubscribed) stringResource(R.string.channel_following) else stringResource(R.string.channel_follow))
                    }
                }

                liveStream?.let { activeLive ->
                    ChannelLiveBanner(
                        stream = activeLive,
                        onClick = { onVideoClick(activeLive) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                // Dynamic tabs: only render if there is at least one non-empty tab
                if (availableTabs.isNotEmpty()) {
                    val selectedIndex = availableTabs.indexOfFirst { it.first == activeTab }.coerceAtLeast(0)
                    if (availableTabs.size <= 3) {
                        NosTubeTabRow(selectedTabIndex = selectedIndex) {
                            availableTabs.forEach { (tab, label) ->
                                NosTubeTab(
                                    selected = tab == activeTab,
                                    onClick = { selectedTab = tab; openedPlaylistId = null },
                                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    } else {
                        NosTubeScrollableTabRow(selectedTabIndex = selectedIndex, edgePadding = 8.dp) {
                            availableTabs.forEach { (tab, label) ->
                                NosTubeTab(
                                    selected = tab == activeTab,
                                    onClick = { selectedTab = tab; openedPlaylistId = null },
                                    text = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            when (activeTab) {
                null -> item {
                    if (extras.isLoading) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.channel_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (liveStream == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.channel_no_content),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                ChannelTab.VIDEOS -> {
                    items(longVideos, key = { it.id }) { video ->
                        VideoFeedItem(
                            video = video,
                            profile = profile,
                            showAuthor = false,
                            onClick = { onVideoClick(video) },
                            onChannelClick = {},
                            onWatchLater = { onWatchLater(video) },
                            onDownload = { onDownload(video) },
                            onShare = { onShare(video) }
                        )
                    }
                }

                ChannelTab.SHORTS -> {
                    val rows = shorts.chunked(2)
                    items(rows.size, key = { idx -> rows[idx].joinToString("_") { it.id } }) { rowIdx ->
                        val pair = rows[rowIdx]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            pair.forEachIndexed { colIdx, shortVideo ->
                                val shortIndex = rowIdx * 2 + colIdx
                                ShortGridTile(
                                    video = shortVideo,
                                    onClick = { onShortClick(shorts, shortIndex) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                ChannelTab.PLAYLISTS -> {
                    val opened = openedPlaylistId?.let { id -> extras.playlists.firstOrNull { it.id == id } }
                    if (opened != null) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { openedPlaylistId = null }) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.channel_playlists))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = opened.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        if (opened.videos.isEmpty()) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.channel_loading_playlist), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            val plPlan = MixedFeedLayout.buildMixedPlan(opened.videos, wideColumns = 1, shortColumns = 2)
                            mixedFeedItems(
                                plan = plPlan,
                                profiles = profiles,
                                shortColumns = 2,
                                onVideoClick = onVideoClick,
                                onShortClick = onShortClick,
                                onChannelClick = { if (it != pubkey) onChannelClick(it) },
                                onWatchLater = onWatchLater,
                                onDownload = onDownload,
                                onShare = onShare
                            )
                        }
                    } else {
                        items(extras.playlists, key = { "playlist_${it.id}" }) { playlist ->
                            PlaylistRowCard(
                                playlist = playlist,
                                onClick = { openedPlaylistId = playlist.id }
                            )
                        }
                    }
                }

                ChannelTab.LIKED -> {
                    val likedPlan = MixedFeedLayout.buildMixedPlan(extras.likedVideos, wideColumns = 1, shortColumns = 2)
                    mixedFeedItems(
                        plan = likedPlan,
                        profiles = profiles,
                        shortColumns = 2,
                        onVideoClick = onVideoClick,
                        onShortClick = onShortClick,
                        onChannelClick = { if (it != pubkey) onChannelClick(it) },
                        onWatchLater = onWatchLater,
                        onDownload = onDownload,
                        onShare = onShare
                    )
                }

                ChannelTab.FOLLOWING -> {
                    items(extras.followingPubkeys, key = { "follow_$it" }) { followedPk ->
                        val followedProfile = profiles[followedPk]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onChannelClick(followedPk) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CreatorAvatar(
                                pictureUrl = followedProfile?.picture,
                                name = followedProfile?.bestName ?: Nip19.shortNpub(followedPk),
                                size = 44.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = followedProfile?.bestName ?: Nip19.shortNpub(followedPk),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    TrustBadge(detail = trustDetails[followedPk])
                                }
                                Text(
                                    text = followedProfile?.nip05 ?: Nip19.shortNpub(followedPk),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
            if (extras.isLoading && availableTabs.isNotEmpty()) {
                item(key = "channel_loading_more") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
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

@Composable
private fun PlaylistRowCard(
    playlist: ChannelPlaylist,
    onClick: () -> Unit
) {
    val coverUrl = playlist.image ?: playlist.videos.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
    val count = maxOf(playlist.videos.size, playlist.videoIds.size + playlist.videoCoords.size)
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(136.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                if (!coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = playlist.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text("$count", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (playlist.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = playlist.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ShortGridTile(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
    ) {
        if (!video.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                    )
                )
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (video.durationSeconds > 0L) {
            val mins = video.durationSeconds / 60
            val secs = video.durationSeconds % 60
            Text(
                text = "%d:%02d".format(mins, secs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun ChannelLiveBanner(
    stream: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ProjectionVermilion.copy(alpha = 0.12f))
            .border(1.dp, ProjectionVermilion.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(128.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0B0B10)),
            contentAlignment = Alignment.Center
        ) {
            var thumbFailed by remember(stream.thumbnailUrl) { mutableStateOf(false) }
            if (!stream.thumbnailUrl.isNullOrBlank() && !thumbFailed) {
                AsyncImage(
                    model = stream.thumbnailUrl,
                    contentDescription = stream.title,
                    contentScale = ContentScale.Crop,
                    onError = { thumbFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Sensors,
                    contentDescription = null,
                    tint = ProjectionVermilion.copy(alpha = 0.65f),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(ProjectionVermilion)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "● ${stringResource(R.string.live_badge)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
                stream.liveViewers?.takeIf { it > 0 }?.let { viewers ->
                    Text(
                        text = stringResource(R.string.live_watching, viewers),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = stream.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
