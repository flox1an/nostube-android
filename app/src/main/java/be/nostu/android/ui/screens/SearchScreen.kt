package be.nostu.android.ui.screens

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.core.nostr.ContentSafety
import be.nostu.android.core.nostr.MixedFeedLayout
import be.nostu.android.core.nostr.NsfwFilterMode
import be.nostu.android.core.nostr.PeopleSearchHitDto
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.SearchClient
import be.nostu.android.core.nostr.TrustScoreManager
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.ui.components.CreatorAvatar
import be.nostu.android.ui.components.mixedFeedItems
import be.nostu.android.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.delay

private val TRENDING_TAGS = listOf(
    "bitcoin", "nostr", "blossom", "music", "podcast", "tech",
    "documentary", "gaming", "art", "science", "cooking", "travel",
    "opensource", "linux", "photography", "comedy", "education", "news"
)

private data class CloudTag(val tag: String, val weight: Float)

private data class TagStyle(
    val bg: Color,
    val fg: Color,
    val size: TextUnit,
    val weight: FontWeight,
    val hPad: Dp,
    val vPad: Dp
)

/**
 * Unified Nostube Search powered by `https://search.nostu.be` (/api/search, /api/people, /api/tags)
 * with instant local Room cache and NIP-50 relay fallback.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    repository: VideoRepository,
    searchClient: SearchClient,
    trustScoreManager: TrustScoreManager,
    profiles: Map<String, ProfileMetadata>,
    nsfwFilterMode: NsfwFilterMode,
    blossomFallbackServers: List<String>,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onShortClick: (List<VideoItem>, Int) -> Unit,
    onChannelClick: (String) -> Unit,
    onWatchLater: (VideoItem) -> Unit,
    onDownload: (VideoItem) -> Unit,
    onShare: (VideoItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    fun dismissKeyboard() {
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val queryState = rememberTextFieldState()
    val query = queryState.text.toString()
    var remoteVideos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var peopleHits by remember { mutableStateOf<List<PeopleSearchHitDto>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    val activePreset by repository.activePreset.collectAsStateWithLifecycle()
    val muteList by repository.muteList.collectAsStateWithLifecycle()
    LaunchedEffect(activePreset) {
        if (activePreset.nsfwPubkeys.isEmpty() && activePreset.blockedPubkeys.isEmpty()) {
            repository.fetchDefaultPreset()
        }
    }
    val homeVideos by remember(nsfwFilterMode) {
        repository.observeHomeVideos(hideNsfw = nsfwFilterMode == NsfwFilterMode.HIDE)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val localResults by remember(query) {
        repository.searchLocalVideos(query.trim())
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val tagCloud = remember(homeVideos, nsfwFilterMode) {
        val hideNsfw = nsfwFilterMode == NsfwFilterMode.HIDE
        val counts = LinkedHashMap<String, Int>()
        for (video in homeVideos) {
            for (raw in video.hashtags) {
                val clean = raw.trim().lowercase().removePrefix("#")
                if (clean.length in 2..28 && (!hideNsfw || !ContentSafety.isNsfwTag(clean))) {
                    counts[clean] = (counts[clean] ?: 0) + 1
                }
            }
        }
        // Seed with curated topics so the cloud is rich even on a cold cache
        TRENDING_TAGS.forEachIndexed { idx, tag ->
            if (!counts.containsKey(tag)) {
                counts[tag] = (TRENDING_TAGS.size - idx).coerceAtLeast(1)
            }
        }
        val top = counts.entries
            .sortedByDescending { it.value }
            .take(28)
        val maxCount = top.maxOfOrNull { it.value } ?: 1
        val minCount = top.minOfOrNull { it.value } ?: 1
        val span = (maxCount - minCount).coerceAtLeast(1)
        top.map { (tag, count) ->
            CloudTag(tag = tag, weight = (count - minCount).toFloat() / span.toFloat())
        }.sortedBy { it.tag.hashCode() }
    }

    // Query search.nostu.be first (matching web app), cache hits in Room + TrustScoreManager, fallback to NIP-50 relays
    LaunchedEffect(query, nsfwFilterMode) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            remoteVideos = emptyList()
            peopleHits = emptyList()
            isSearching = false
            return@LaunchedEffect
        }
        delay(320)
        isSearching = true
        val apiRes = searchClient.searchVideosAndPeople(
            query = trimmed,
            nsfwFilter = nsfwFilterMode,
            blossomFallbackServers = blossomFallbackServers
        )
        isSearching = false
        apiRes.onSuccess { resp ->
            remoteVideos = resp.videos
            peopleHits = resp.people
            repository.cacheSearchHits(resp.videos, resp.people)
            val newTrustScores = resp.people
                .filter { it.globalTrustScore > 0.0 }
                .associate { it.pubkey to it.globalTrustScore }
            trustScoreManager.updateScores(newTrustScores)
        }.onFailure {
            // Fallback to NIP-50 relay search when offline or search.nostu.be unreachable
            repository.searchRelays(trimmed)
        }
    }

    val nsfwWarning = stringResource(R.string.search_nsfw)
    val mergedVideos = remember(remoteVideos, localResults, nsfwFilterMode, activePreset, muteList, nsfwWarning) {
        val nsfwAuthors = activePreset.nsfwPubkeys.mapTo(HashSet()) { it.lowercase() }
        val blockedAuthors = activePreset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() }
        val blockedEvents = activePreset.blockedEvents.mapTo(HashSet()) { it.lowercase() }
        val hideNsfw = nsfwFilterMode == NsfwFilterMode.HIDE
        val markNsfw = nsfwFilterMode == NsfwFilterMode.WARNING

        val byId = LinkedHashMap<String, VideoItem>()
        remoteVideos.forEach { byId[it.id] = it }
        localResults.forEach { byId.putIfAbsent(it.id, it) }
        byId.values
            .asSequence()
            .filter {
                it.pubkey.lowercase() !in blockedAuthors &&
                    it.id.lowercase() !in blockedEvents &&
                    !muteList.isVideoMuted(it)
            }
            .map { video ->
                val isNsfwVideo = video.contentWarning != null ||
                    video.pubkey.lowercase() in nsfwAuthors ||
                    video.hashtags.any { ContentSafety.isNsfwTag(it) }
                if (markNsfw && video.contentWarning == null && isNsfwVideo) {
                    video.copy(contentWarning = nsfwWarning)
                } else {
                    video
                }
            }
            .filter { video ->
                !hideNsfw || (
                    video.contentWarning == null &&
                        video.pubkey.lowercase() !in nsfwAuthors &&
                        video.hashtags.none { ContentSafety.isNsfwTag(it) }
                    )
            }
            .toList()
    }
    val visiblePeople = remember(peopleHits, nsfwFilterMode, activePreset, muteList) {
        val blocked = activePreset.blockedPubkeys.mapTo(HashSet()) { it.lowercase() }
        val nsfw = activePreset.nsfwPubkeys.mapTo(HashSet()) { it.lowercase() }
        peopleHits.filter { person ->
            val pk = person.pubkey.lowercase()
            !muteList.isAuthorMuted(pk) && pk !in blocked && (nsfwFilterMode != NsfwFilterMode.HIDE || pk !in nsfw)
        }
    }
    val mixedPlan = remember(mergedVideos) {
        MixedFeedLayout.buildMixedPlan(videos = mergedVideos, wideColumns = 1, shortColumns = 2)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    dismissKeyboard()
                    onBack()
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.search_back))
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 46.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            state = queryState,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            onKeyboardAction = KeyboardActionHandler { _ ->
                                dismissKeyboard()
                                if (query.isNotBlank()) repository.searchRelays(query.trim())
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (isSearching) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(horizontal = 10.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { queryState.clearText() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.search_clear),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
        }

        if (query.isBlank()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.search_explore_topics),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    tagCloud.forEach { item ->
                        val (bgColor, textColor, fontSize, fontWeight, hPad, vPad) = when {
                            item.weight >= 0.65f -> TagStyle(
                                bg = MaterialTheme.colorScheme.primaryContainer,
                                fg = MaterialTheme.colorScheme.onPrimaryContainer,
                                size = 15.sp,
                                weight = FontWeight.SemiBold,
                                hPad = 14.dp,
                                vPad = 8.dp
                            )
                            item.weight >= 0.30f -> TagStyle(
                                bg = MaterialTheme.colorScheme.secondaryContainer,
                                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                                size = 14.sp,
                                weight = FontWeight.Medium,
                                hPad = 12.dp,
                                vPad = 7.dp
                            )
                            else -> TagStyle(
                                bg = MaterialTheme.colorScheme.surfaceContainerHigh,
                                fg = MaterialTheme.colorScheme.onSurfaceVariant,
                                size = 13.sp,
                                weight = FontWeight.Normal,
                                hPad = 11.dp,
                                vPad = 6.dp
                            )
                        }
                        Surface(
                            color = bgColor,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { queryState.setTextAndPlaceCursorAtEnd("#${item.tag}") }
                        ) {
                            Text(
                                text = "#${item.tag}",
                                color = textColor,
                                fontSize = fontSize,
                                fontWeight = fontWeight,
                                modifier = Modifier.padding(horizontal = hPad, vertical = vPad)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(96.dp))
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp),
                modifier = Modifier.weight(1f)
            ) {
                // People / Creators results from search.nostu.be/api/people
                if (visiblePeople.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.search_creators),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(visiblePeople, key = { it.pubkey }) { person ->
                                val displayName = person.displayName?.takeIf { it.isNotBlank() }
                                    ?: person.name?.takeIf { it.isNotBlank() }
                                    ?: person.npub.take(12)
                                val trustPct = (person.globalTrustScore * 100).toInt().coerceIn(0, 100)
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .width(176.dp)
                                        .clickable {
                                            dismissKeyboard()
                                            onChannelClick(person.pubkey)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CreatorAvatar(
                                            pictureUrl = person.picture,
                                            name = displayName,
                                            size = 38.dp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = displayName,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = pluralStringResource(R.plurals.search_video_count, person.videoCount, person.videoCount) + if (trustPct > 0) " · $trustPct%" else "",
                                                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                }

                if (mergedVideos.isEmpty() && !isSearching) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(stringResource(R.string.search_no_results, query), style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.search_try_another),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    mixedFeedItems(
                        plan = mixedPlan,
                        profiles = profiles,
                        shortColumns = 2,
                        blurNsfwPreview = nsfwFilterMode == NsfwFilterMode.WARNING,
                        onVideoClick = {
                            dismissKeyboard()
                            onVideoClick(it)
                        },
                        onShortClick = { list, index ->
                            dismissKeyboard()
                            onShortClick(list, index)
                        },
                        onChannelClick = {
                            dismissKeyboard()
                            onChannelClick(it)
                        },
                        onWatchLater = onWatchLater,
                        onDownload = onDownload,
                        onShare = onShare
                    )
                }
            }
        }
    }
}
