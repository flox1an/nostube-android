package be.nostu.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.MixedFeedLayout
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.local.DownloadEntity
import be.nostu.android.data.local.OwnUpload
import be.nostu.android.data.local.WatchHistoryEntity
import be.nostu.android.ui.components.NosTubeTab
import be.nostu.android.ui.components.NosTubeTabRow
import be.nostu.android.ui.components.mixedFeedItems
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.TabularNumeralStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    allVideosMap: Map<String, VideoItem>,
    profiles: Map<String, ProfileMetadata>,
    watchHistory: List<WatchHistoryEntity>,
    watchLaterIds: List<String>,
    downloads: List<DownloadEntity>,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (List<VideoItem>, Int) -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onShare: (VideoItem) -> Unit,
    /** Own uploads whose post expires, so their files can be removed from the Blossom servers. */
    expiringUploads: List<OwnUpload> = emptyList(),
    onCleanExpired: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.library_title)) })

        NosTubeTabRow(selectedTabIndex = selectedTab) {
            NosTubeTab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.library_history)) },
                icon = { Icon(Icons.Rounded.History, null, modifier = Modifier.size(24.dp)) }
            )
            NosTubeTab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.library_watch_later)) },
                icon = { Icon(Icons.Rounded.Bookmark, null, modifier = Modifier.size(24.dp)) }
            )
            NosTubeTab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text(stringResource(R.string.library_offline_count, downloads.size)) },
                icon = { Icon(Icons.Rounded.DownloadDone, null, modifier = Modifier.size(24.dp)) }
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(top = 10.dp, bottom = 96.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (expiringUploads.isNotEmpty()) {
                item { ExpiringUploadsSection(expiringUploads, onCleanExpired) }
            }
            when (selectedTab) {
                0 -> {
                    val historyVideos = watchHistory.mapNotNull { allVideosMap[it.videoId] }
                    val progressMap = watchHistory.associate { h ->
                        h.videoId to if (h.durationMs > 0) (h.positionMs.toFloat() / h.durationMs.toFloat()) else 0f
                    }
                    if (historyVideos.isEmpty()) {
                        item { EmptyLibraryMessage(stringResource(R.string.library_history_empty)) }
                    } else {
                        val historyPlan = MixedFeedLayout.buildMixedPlan(historyVideos, wideColumns = 1, shortColumns = 2)
                        mixedFeedItems(
                            plan = historyPlan,
                            profiles = profiles,
                            shortColumns = 2,
                            watchProgressMap = progressMap,
                            onVideoClick = onVideoClick,
                            onShortClick = onShortClick,
                            onChannelClick = onChannelClick,
                            onWatchLater = onWatchLater,
                            onDownload = onDownload,
                            onShare = onShare
                        )
                    }
                }

                1 -> {
                    val savedVideos = watchLaterIds.mapNotNull { allVideosMap[it] }
                    if (savedVideos.isEmpty()) {
                        item { EmptyLibraryMessage(stringResource(R.string.library_watch_later_empty)) }
                    } else {
                        val savedPlan = MixedFeedLayout.buildMixedPlan(savedVideos, wideColumns = 1, shortColumns = 2)
                        mixedFeedItems(
                            plan = savedPlan,
                            profiles = profiles,
                            shortColumns = 2,
                            onVideoClick = onVideoClick,
                            onShortClick = onShortClick,
                            onChannelClick = onChannelClick,
                            onWatchLater = onWatchLater,
                            onDownload = onDownload,
                            onShare = onShare
                        )
                    }
                }

                2 -> {
                    if (downloads.isEmpty()) {
                        item { EmptyLibraryMessage(stringResource(R.string.library_offline_empty)) }
                    } else {
                        val offlineShorts = downloads.mapNotNull { allVideosMap[it.videoId] }.filter { it.isShort }
                        items(downloads, key = { it.videoId }) { dl ->
                            val video = allVideosMap[dl.videoId]
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                                    .clickable(enabled = video != null) {
                                        video?.let { v ->
                                            if (v.isShort) {
                                                val idx = offlineShorts.indexOfFirst { it.id == v.id }.coerceAtLeast(0)
                                                onShortClick(offlineShorts, idx)
                                            } else {
                                                onVideoClick(v)
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = video?.title ?: dl.videoId.take(16),
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        val sizeMb = dl.fileSizeBytes / (1024f * 1024f)
                                        Text(
                                            text = stringResource(R.string.library_download_details, when (dl.status) {
                                                "DOWNLOADING" -> stringResource(R.string.library_status_downloading)
                                                "COMPLETED" -> stringResource(R.string.library_status_completed)
                                                "FAILED" -> stringResource(R.string.library_status_failed)
                                                else -> dl.status
                                            }, dl.qualityLabel, "%.1f".format(sizeMb)),
                                            style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (dl.status == "DOWNLOADING") {
                                            Spacer(Modifier.height(8.dp))
                                            LinearProgressIndicator(
                                                progress = { dl.progress },
                                                color = ProjectionVermilion,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    IconButton(
                                        onClick = { onDeleteDownload(dl.videoId) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.library_delete_download))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpiringUploadsSection(uploads: List<OwnUpload>, onCleanNow: () -> Unit) {
    val now = System.currentTimeMillis() / 1000L
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.library_expiring_title), style = MaterialTheme.typography.titleSmall)
            uploads.sortedBy { it.expiresAt }.forEach { upload ->
                val hoursLeft = (upload.expiresAt - now) / 3600L
                Text(
                    text = "${upload.title} · " + if (hoursLeft <= 0) {
                        stringResource(R.string.library_expiring_expired)
                    } else {
                        stringResource(R.string.library_expiring_in, hoursLeft)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (uploads.any { it.expiresAt <= now }) {
                Button(onClick = onCleanNow) { Text(stringResource(R.string.library_clean_now)) }
            }
        }
    }
}

@Composable
private fun EmptyLibraryMessage(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
