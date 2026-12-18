package be.nostu.android.ui.components

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import be.nostu.android.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import be.nostu.android.core.nostr.BrowseSource
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.RelayBrowsing
import be.nostu.android.core.nostr.RelayConfig
import be.nostu.android.core.nostr.RelayConnectionState
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.ui.theme.RelayAmber
import be.nostu.android.ui.theme.RelayEmerald
import be.nostu.android.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.launch

/**
 * Compact mobile bottom sheet consolidating feed policy switches:
 * - Daily grouping ("One per creator per day")
 * - Trust filter (with live hidden-video count)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedFiltersBottomSheet(
    groupPerDayEnabled: Boolean,
    groupedHiddenCount: Int,
    trustFilterEnabled: Boolean,
    trustHiddenCount: Int,
    onToggleGroupPerDay: (Boolean) -> Unit,
    onToggleTrustFilter: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.feed_filters),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 1. One per creator per day
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleGroupPerDay(!groupPerDayEnabled) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = if (groupPerDayEnabled) NostubeViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.feed_one_per_day),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (groupPerDayEnabled && groupedHiddenCount > 0) {
                            stringResource(R.string.feed_grouping_count, groupedHiddenCount)
                        } else {
                            stringResource(R.string.feed_grouping_explanation)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = groupPerDayEnabled,
                    onCheckedChange = onToggleGroupPerDay,
                    colors = SwitchDefaults.colors(checkedTrackColor = NostubeViolet)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 2. Trust filter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onToggleTrustFilter() }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (trustFilterEnabled) NostubeViolet else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.feed_trust_filter),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            trustFilterEnabled && trustHiddenCount > 0 ->
                                pluralStringResource(R.plurals.feed_hidden_videos, trustHiddenCount, trustHiddenCount)
                            trustFilterEnabled ->
                                stringResource(R.string.feed_trust_enabled)
                            else ->
                                stringResource(R.string.feed_trust_disabled)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (trustFilterEnabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
                Switch(
                    checked = trustFilterEnabled,
                    onCheckedChange = { onToggleTrustFilter() },
                    colors = SwitchDefaults.colors(checkedTrackColor = NostubeViolet)
                )
            }
        }
    }
}

/**
 * First-time warning dialog when disabling the Trust Filter (mirrors nostu.be `useTrustFilter.tsx`).
 */
@Composable
fun TrustFilterWarningDialog(
    onKeepEnabled: () -> Unit,
    onDisableAnyway: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onKeepEnabled,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text(stringResource(R.string.feed_trust_warning_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.feed_trust_warning_explanation),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.feed_trust_warning_followed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.feed_trust_warning_unvetted),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        confirmButton = {
            Button(onClick = onKeepEnabled) {
                Text(stringResource(R.string.feed_keep_filter))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDisableAnyway) {
                Text(stringResource(R.string.feed_show_all_videos))
            }
        }
    )
}

/**
 * Slim collapsible active-source status bar displayed inside Home's auto-hiding header
 * when browsing a custom relay or NIP-51 relay set. Scrolls/hides away with the header.
 */
@Composable
fun RelayBrowseStatusStrip(
    source: BrowseSource,
    isSaved: Boolean,
    profiles: Map<String, ProfileMetadata>,
    onSaveSource: (BrowseSource) -> Unit,
    onRemoveSavedSource: (String) -> Unit,
    onResetToMyFeed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember(source) { mutableStateOf(false) }
    val key = remember(source) { RelayBrowsing.sourceKey(source) }
    val authorPubkey = remember(source.address) {
        source.address?.let { RelayBrowsing.decodeRelaySet(it).getOrNull()?.pubkey }
    }
    val relayCountText = pluralStringResource(R.plurals.feed_relays, source.relays.size, source.relays.size)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (source.isRelaySet) Icons.Rounded.Layers else Icons.Rounded.Wifi,
                contentDescription = null,
                tint = NostubeViolet,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = source.title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = "· $relayCountText",
                style = MaterialTheme.typography.labelSmall.merge(TabularNumeralStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) stringResource(R.string.feed_collapse_source) else stringResource(R.string.feed_expand_source),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onResetToMyFeed,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.feed_my_feed), style = MaterialTheme.typography.labelMedium)
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                if (authorPubkey != null) {
                    val profile = profiles[authorPubkey]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CreatorAvatar(
                            pictureUrl = profile?.picture,
                            name = profile?.bestName ?: Nip19.shortNpub(authorPubkey),
                            size = 20.dp
                        )
                        Text(
                            text = stringResource(R.string.feed_by, profile?.bestName ?: Nip19.shortNpub(authorPubkey)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (source.address != null) {
                    Text(
                        text = source.address,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    source.relays.forEach { url ->
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isSaved) onRemoveSavedSource(key) else onSaveSource(source)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isSaved) stringResource(R.string.feed_remove_device) else stringResource(R.string.feed_save_device),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full Web-parity Relay Source Picker Bottom Sheet:
 * - Search/filter across all sources + direct open for typed hostname/URL or `naddr1…`
 * - My feed / Default feed
 * - Your read relays (with live connection status)
 * - Saved on this device (with quick delete)
 * - NIP-51 Favourite relays (kind 10012)
 * - NIP-51 Relay sets (kind 30002, preview-before-connect)
 * - Add relay… / Open relay set… / Manage in Settings
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelaySourcePickerSheet(
    isLoggedIn: Boolean,
    activeSource: BrowseSource?,
    configuredRelays: List<RelayConfig>,
    relayStates: Map<String, RelayConnectionState>,
    savedSources: List<BrowseSource>,
    favoriteRelayUrls: List<String>,
    nip51RelaySets: List<BrowseSource>,
    relaySetsLoading: Boolean,
    profiles: Map<String, ProfileMetadata>,
    onSelectSource: (BrowseSource?) -> Unit,
    onSaveSource: (BrowseSource) -> Unit,
    onRemoveSavedSource: (String) -> Unit,
    onResolveRelaySet: suspend (String) -> Result<BrowseSource>,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var query by remember { mutableStateOf("") }
    var addRelayInitial by remember { mutableStateOf<String?>(null) }
    var openSetRequest by remember { mutableStateOf<Pair<String?, BrowseSource?>?>(null) }

    val readRelays = remember(configuredRelays) { configuredRelays.filter { it.read } }
    val readUrlSet = remember(readRelays) { readRelays.map { it.url.trimEnd('/') }.toSet() }
    val publicFavorites = remember(favoriteRelayUrls, readUrlSet) {
        favoriteRelayUrls.filter { it.trimEnd('/') !in readUrlSet }
    }
    val currentKey = remember(activeSource) { activeSource?.let { RelayBrowsing.sourceKey(it) } }
    val connectedCount = relayStates.values.count { it == RelayConnectionState.CONNECTED }
    val totalReadCount = readRelays.size

    val q = query.trim().lowercase()
    fun matches(vararg values: String?): Boolean =
        q.isEmpty() || values.any { it?.lowercase()?.contains(q) == true }

    val isNaddrQuery = RelayBrowsing.isNaddrInput(q)
    val typedUrl = remember(query) {
        if (q.isNotEmpty() && !isNaddrQuery && ('.' in q || ':' in q)) {
            RelayBrowsing.normalizeBrowseRelay(query).getOrNull()
        } else null
    }
    val knownSingleUrls = remember(readUrlSet, publicFavorites, savedSources) {
        readUrlSet +
            publicFavorites.map { it.trimEnd('/') } +
            savedSources.filter { it.address == null && it.relays.size == 1 }.map { it.relays.first().trimEnd('/') }
    }
    val showTypedUrl = typedUrl != null && typedUrl.trimEnd('/') !in knownSingleUrls

    val myFeedLabel = if (isLoggedIn) stringResource(R.string.feed_my_feed) else stringResource(R.string.feed_default_feed)
    val myFeedDetail = if (isLoggedIn) {
        stringResource(R.string.feed_read_relays_connected, connectedCount, totalReadCount)
    } else {
        stringResource(R.string.feed_default_relays_connected, connectedCount, totalReadCount)
    }

    val shownRead = readRelays.filter { matches(it.name, it.url) }
    val shownSaved = savedSources.filter { s -> matches(s.title, *s.relays.toTypedArray()) }
    val shownPublicFavs = publicFavorites.filter { matches(it) }
    val shownSets = nip51RelaySets.filter { s -> matches(s.title, *s.relays.toTypedArray()) }
    val showMyFeed = matches(myFeedLabel, "all relays")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.feed_browse_source),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.feed_browse_source_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.feed_search_relays)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.feed_clear_search))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                if (showMyFeed) {
                    item(key = "my_feed") {
                        SourceRow(
                            title = myFeedLabel,
                            subtitle = myFeedDetail,
                            selected = activeSource == null,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = if (activeSource == null) NostubeViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                onSelectSource(null)
                                onDismiss()
                            }
                        )
                    }
                }

                if (showTypedUrl) {
                    item(key = "typed_url") {
                        SourceRow(
                            title = stringResource(R.string.feed_open_this_relay),
                            subtitle = typedUrl,
                            selected = false,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = NostubeViolet,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                RelayBrowsing.relaySource(typedUrl).onSuccess {
                                    onSelectSource(it)
                                    onDismiss()
                                }
                            }
                        )
                    }
                }

                if (isNaddrQuery) {
                    item(key = "typed_naddr") {
                        SourceRow(
                            title = stringResource(R.string.feed_preview_relay_set),
                            subtitle = query.trim(),
                            selected = false,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = NostubeViolet,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                openSetRequest = query.trim() to null
                            }
                        )
                    }
                }

                if (shownRead.isNotEmpty()) {
                    item(key = "hdr_read") { SourceSectionHeader(stringResource(R.string.feed_your_read_relays)) }
                    items(shownRead, key = { "read:${it.url}" }) { relay ->
                        val st = relayStates[relay.url.trimEnd('/')] ?: RelayConnectionState.DISCONNECTED
                        val dotColor = if (st == RelayConnectionState.CONNECTED) RelayEmerald else RelayAmber
                        val relayKey = RelayBrowsing.relaySource(relay.url).getOrNull()?.let { RelayBrowsing.sourceKey(it) }
                        SourceRow(
                            title = relay.name.ifBlank { RelayBrowsing.shortRelayHost(relay.url) },
                            subtitle = relay.url,
                            selected = currentKey != null && currentKey == relayKey,
                            leading = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                            },
                            onClick = {
                                RelayBrowsing.relaySource(relay.url).onSuccess {
                                    onSelectSource(it)
                                    onDismiss()
                                }
                            }
                        )
                    }
                }

                if (shownSaved.isNotEmpty()) {
                    item(key = "hdr_saved") { SourceSectionHeader(stringResource(R.string.feed_saved_on_device)) }
                    items(shownSaved, key = { "saved:${RelayBrowsing.sourceKey(it)}" }) { saved ->
                        val key = RelayBrowsing.sourceKey(saved)
                        val detail = if (saved.relays.size == 1 && saved.address == null) {
                            saved.relays.first()
                        } else {
                            pluralStringResource(R.plurals.feed_relays, saved.relays.size, saved.relays.size)
                        }
                        SourceRow(
                            title = saved.title,
                            subtitle = detail,
                            selected = currentKey == key,
                            leading = {
                                Icon(
                                    imageVector = if (saved.isRelaySet) Icons.Rounded.Layers else Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            trailing = {
                                IconButton(
                                    onClick = { onRemoveSavedSource(key) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.feed_remove_saved_source),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = {
                                if (saved.address != null) {
                                    openSetRequest = saved.address to null
                                } else {
                                    onSelectSource(saved)
                                    onDismiss()
                                }
                            }
                        )
                    }
                }

                if (shownPublicFavs.isNotEmpty()) {
                    item(key = "hdr_pub_favs") { SourceSectionHeader(stringResource(R.string.feed_favourite_relays)) }
                    items(shownPublicFavs, key = { "pubfav:$it" }) { url ->
                        val relayKey = RelayBrowsing.relaySource(url).getOrNull()?.let { RelayBrowsing.sourceKey(it) }
                        SourceRow(
                            title = RelayBrowsing.shortRelayHost(url),
                            subtitle = url,
                            selected = currentKey != null && currentKey == relayKey,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                RelayBrowsing.relaySource(url).onSuccess {
                                    onSelectSource(it)
                                    onDismiss()
                                }
                            }
                        )
                    }
                }

                if (shownSets.isNotEmpty() || relaySetsLoading) {
                    item(key = "hdr_sets") { SourceSectionHeader(stringResource(R.string.feed_relay_sets)) }
                    items(shownSets, key = { "set:${RelayBrowsing.sourceKey(it)}" }) { set ->
                        val key = RelayBrowsing.sourceKey(set)
                        SourceRow(
                            title = set.title,
                            subtitle = pluralStringResource(R.plurals.feed_relay_preview, set.relays.size, set.relays.size),
                            selected = currentKey == key,
                            leading = {
                                Icon(
                                    imageVector = Icons.Rounded.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            onClick = {
                                openSetRequest = null to set
                            }
                        )
                    }
                    if (relaySetsLoading) {
                        item(key = "sets_loading") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(R.string.feed_loading_relay_lists),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                item(key = "divider_actions") {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }

                item(key = "act_add_relay") {
                    SourceActionRow(
                        icon = Icons.Rounded.Add,
                        label = stringResource(R.string.feed_add_relay),
                        onClick = {
                            addRelayInitial = if (isNaddrQuery) "" else query.trim()
                        }
                    )
                }
                item(key = "act_open_set") {
                    SourceActionRow(
                        icon = Icons.Rounded.Link,
                        label = stringResource(R.string.feed_open_set_action),
                        onClick = {
                            openSetRequest = (if (isNaddrQuery) query.trim() else "") to null
                        }
                    )
                }
                item(key = "act_settings") {
                    SourceActionRow(
                        icon = Icons.Rounded.Settings,
                        label = stringResource(R.string.feed_manage_relays),
                        onClick = {
                            onDismiss()
                            onOpenSettings()
                        }
                    )
                }
            }
        }
    }

    if (addRelayInitial != null) {
        AddRelayDialog(
            initialValue = addRelayInitial.orEmpty(),
            onDismiss = { addRelayInitial = null },
            onOpenRelay = { source, saveOnDevice ->
                if (saveOnDevice) onSaveSource(source)
                onSelectSource(source)
                addRelayInitial = null
                onDismiss()
            }
        )
    }

    if (openSetRequest != null) {
        val (initialAddr, initialPreview) = openSetRequest!!
        OpenRelaySetDialog(
            initialAddress = initialAddr,
            initialPreview = initialPreview,
            profiles = profiles,
            onResolveRelaySet = onResolveRelaySet,
            onDismiss = { openSetRequest = null },
            onOpenSet = { source, saveOnDevice ->
                if (saveOnDevice) onSaveSource(source)
                onSelectSource(source)
                openSetRequest = null
                onDismiss()
            }
        )
    }
}

@Composable
private fun SourceSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp)
    )
}

@Composable
private fun SourceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            leading()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.feed_selected),
                tint = NostubeViolet,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SourceActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = NostubeViolet,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AddRelayDialog(
    initialValue: String,
    onDismiss: () -> Unit,
    onOpenRelay: (BrowseSource, Boolean) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }
    var saveLocally by remember { mutableStateOf(false) }

    val parsedResult = remember(value) {
        if (value.isBlank()) null else RelayBrowsing.relaySource(value)
    }
    val parsedSource = parsedResult?.getOrNull()
    val errorMsg = parsedResult?.exceptionOrNull()?.message

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feed_open_a_relay)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.feed_open_relay_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.feed_relay_url)) },
                    placeholder = { Text("wss://relay.example.com") },
                    singleLine = true,
                    isError = errorMsg != null,
                    supportingText = {
                        Text(
                            text = errorMsg
                                ?: parsedSource?.let { stringResource(R.string.feed_opens, it.relays.first()) }
                                ?: stringResource(R.string.feed_hostname_hint)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { saveLocally = !saveLocally }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = saveLocally, onCheckedChange = { saveLocally = it })
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(stringResource(R.string.feed_save_on_device), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = stringResource(R.string.feed_save_local_description),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = parsedSource != null,
                onClick = { parsedSource?.let { onOpenRelay(it, saveLocally) } }
            ) {
                Text(stringResource(R.string.feed_open_relay))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.feed_cancel)) }
        }
    )
}

@Composable
private fun OpenRelaySetDialog(
    initialAddress: String?,
    initialPreview: BrowseSource?,
    profiles: Map<String, ProfileMetadata>,
    onResolveRelaySet: suspend (String) -> Result<BrowseSource>,
    onDismiss: () -> Unit,
    onOpenSet: (BrowseSource, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val unavailableMessage = stringResource(R.string.feed_set_unavailable)
    var addressInput by remember { mutableStateOf(initialAddress.orEmpty()) }
    var preview by remember { mutableStateOf(initialPreview) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var saveLocally by remember { mutableStateOf(false) }

    fun runPreview(addr: String) {
        if (addr.isBlank()) return
        scope.launch {
            loading = true
            errorMsg = null
            preview = null
            onResolveRelaySet(addr)
                .onSuccess { preview = it }
                .onFailure { errorMsg = it.message ?: unavailableMessage }
            loading = false
        }
    }

    LaunchedEffect(initialAddress, initialPreview) {
        if (!initialAddress.isNullOrBlank() && initialPreview == null) {
            runPreview(initialAddress)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feed_open_a_relay_set)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (initialPreview != null) {
                        stringResource(R.string.feed_check_relays)
                    } else {
                        stringResource(R.string.feed_paste_set)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (initialPreview == null) {
                    OutlinedTextField(
                        value = addressInput,
                        onValueChange = {
                            addressInput = it
                            preview = null
                            errorMsg = null
                        },
                        label = { Text(stringResource(R.string.feed_set_address)) },
                        placeholder = { Text("naddr1…") },
                        singleLine = true,
                        isError = errorMsg != null,
                        supportingText = {
                            Text(
                                text = errorMsg
                                    ?: if (loading) stringResource(R.string.feed_looking_up_set)
                                    else stringResource(R.string.feed_public_entries)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        enabled = addressInput.isNotBlank() && !loading,
                        onClick = { runPreview(addressInput) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.feed_preview_relays))
                    }
                }

                preview?.let { set ->
                    val authorPubkey = remember(set.address) {
                        set.address?.let { RelayBrowsing.decodeRelaySet(it).getOrNull()?.pubkey }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = set.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (authorPubkey != null) {
                                val profile = profiles[authorPubkey]
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CreatorAvatar(
                                        pictureUrl = profile?.picture,
                                        name = profile?.bestName ?: Nip19.shortNpub(authorPubkey),
                                        size = 20.dp
                                    )
                                    Text(
                                        text = stringResource(R.string.feed_by, profile?.bestName ?: Nip19.shortNpub(authorPubkey)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = pluralStringResource(R.plurals.feed_relay_colon, set.relays.size, set.relays.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            set.relays.take(8).forEach { url ->
                                Text(
                                    text = "• $url",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (set.relays.size > 8) {
                                Text(
                                    text = stringResource(R.string.feed_more, set.relays.size - 8),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { saveLocally = !saveLocally }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = saveLocally, onCheckedChange = { saveLocally = it })
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.feed_save_on_device), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = preview != null,
                onClick = { preview?.let { onOpenSet(it, saveLocally) } }
            ) {
                Text(stringResource(R.string.feed_open_relay_set))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.feed_cancel)) }
        }
    )
}
