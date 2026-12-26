package be.nostu.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.NosTubeApplication
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.DefaultNosTubeConfig
import be.nostu.android.core.nostr.OutboxRouter
import be.nostu.android.core.nostr.allowLocalhostMedia
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.NsfwFilterMode
import be.nostu.android.core.nostr.RelayConfig
import be.nostu.android.core.nostr.RelayConnectionState
import be.nostu.android.core.nostr.SignerMode
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.data.local.AppPreferences
import be.nostu.android.data.local.UserSettings
import be.nostu.android.player.MediaCacheProvider
import be.nostu.android.ui.theme.FontSizePreset
import be.nostu.android.ui.theme.LiveCrimson
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.ui.theme.RelayAmber
import be.nostu.android.ui.theme.RelayEmerald
import be.nostu.android.ui.theme.TabularNumeralStyle
import be.nostu.android.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    account: AccountState,
    settings: UserSettings,
    relayStates: Map<String, RelayConnectionState>,
    signerManager: SignerManager,
    preferences: AppPreferences,
    onLaunchAmberLogin: () -> Unit,
    onEditProfile: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    blossomProbe: suspend (String) -> Boolean = { false },
    /** Replaces the configured relays with the account's own kind 10002 list. */
    onRestoreRelays: suspend () -> Result<List<RelayConfig>> = { Result.failure(IllegalStateException("Not available")) },
    /** Signed-in user's synced NIP-65 Inbox/Outbox list (kind 10002). */
    ownNip65Relays: List<RelayConfig> = emptyList(),
    /** Publishes updated NIP-65 Inbox/Outbox relays (`kind 10002`) to Nostr. */
    onPublishNip65Relays: suspend (List<RelayConfig>) -> Result<List<RelayConfig>> = { Result.failure(IllegalStateException("Not available")) },
    /** Replaces the configured Blossom servers with the account's own kind 10063 list. */
    onRestoreBlossomServers: suspend () -> Result<List<BlossomServerConfig>> = { Result.failure(IllegalStateException("Not available")) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val keyField = rememberTextFieldState()
    val keyInput = keyField.text.toString()
    var authError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(keyField) {
        snapshotFlow { keyField.text.toString() }.collect { authError = null }
    }
    var newRelayUrl by remember { mutableStateOf("") }
    var newNip65RelayUrl by remember { mutableStateOf("") }
    var newPrivateRelayUrl by remember { mutableStateOf("") }
    var nip65Draft by remember(ownNip65Relays) { mutableStateOf(ownNip65Relays) }
    var nip65Publishing by remember { mutableStateOf(false) }
    var nip65Note by remember { mutableStateOf<String?>(null) }
    var newBlossomUrl by remember { mutableStateOf("") }
    var nwcInput by remember(settings.nwcUri) { mutableStateOf(settings.nwcUri) }
    var cacheBytes by remember { mutableLongStateOf(MediaCacheProvider.cacheSizeBytes(context)) }
    val app = context.applicationContext as NosTubeApplication
    var thumbCacheBytes by remember { mutableLongStateOf(app.thumbnailCacheSizeBytes()) }
    var pendingNsfwMode by remember { mutableStateOf<NsfwFilterMode?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.settings_back))
                }
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Account & Signer Section
            Text(stringResource(R.string.settings_account), style = MaterialTheme.typography.titleMedium)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (account.isLoggedIn) {
                        Text(
                            text = stringResource(R.string.settings_signed_in, stringResource(when (account.mode) {
                                SignerMode.GUEST -> R.string.settings_mode_guest
                                SignerMode.LOCAL_NSEC -> R.string.settings_mode_local_nsec
                                SignerMode.AMBER_NIP55 -> R.string.settings_mode_amber_nip55
                                SignerMode.READ_ONLY_NPUB -> R.string.settings_mode_read_only_npub
                            })),
                            style = MaterialTheme.typography.titleSmall,
                            color = RelayEmerald
                        )
                        Text(
                            text = account.npub ?: Nip19.shortNpub(account.pubkeyHex.orEmpty()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (account.canSign) {
                            OutlinedButton(onClick = onEditProfile, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.profile_edit))
                            }
                        }
                        OutlinedButton(
                            onClick = { signerManager.logout() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.settings_sign_out))
                        }
                    } else {
                        Text(stringResource(R.string.settings_guest_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        if (signerManager.isAmberInstalled()) {
                            Button(
                                onClick = onLaunchAmberLogin,
                                colors = ButtonDefaults.buttonColors(containerColor = ProjectionVermilion),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Key, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_sign_in_amber))
                            }
                        }

                        OutlinedSecureTextField(
                            state = keyField,
                            label = { Text("nsec1… or npub1…") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        authError?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    val res = if (keyInput.trim().startsWith("npub", true)) {
                                        signerManager.loginReadOnlyNpub(keyInput)
                                    } else {
                                        signerManager.loginWithNsecOrHex(keyInput)
                                    }
                                    res.onSuccess { keyField.clearText() }
                                        .onFailure { authError = it.message }
                                },
                                enabled = keyInput.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.settings_sign_in))
                            }
                            OutlinedButton(
                                onClick = { signerManager.loginWithNewKeyPair() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.settings_create_key))
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2. Appearance & Playback
            Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { scope.launch { preferences.setThemeMode(mode) } },
                        label = { Text(stringResource(when (mode) {
                            ThemeMode.SYSTEM -> R.string.settings_theme_system
                            ThemeMode.DARK -> R.string.settings_theme_dark
                            ThemeMode.LIGHT -> R.string.settings_theme_light
                        })) }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.settings_text_size), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.settings_text_size_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FontSizePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = settings.fontSizePreset == preset,
                            onClick = { scope.launch { preferences.setFontSizePreset(preset) } },
                            label = { Text(stringResource(when (preset) {
                                FontSizePreset.STANDARD -> R.string.settings_size_standard
                                FontSizePreset.LARGE -> R.string.settings_size_large
                                FontSizePreset.XLARGE -> R.string.settings_size_extra_large
                            })) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.settings_chat_images), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.settings_chat_images_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatImages.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.chatImages == mode,
                            onClick = { scope.launch { preferences.setChatImages(mode) } },
                            label = { Text(stringResource(when (mode) {
                                ChatImages.TRUSTED -> R.string.settings_chat_images_trusted
                                ChatImages.ALL -> R.string.settings_chat_images_all
                                ChatImages.OFF -> R.string.settings_chat_images_off
                            })) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.settings_content_safety), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.settings_content_safety_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NsfwFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.effectiveNsfwFilter == mode,
                            onClick = {
                                if (mode == NsfwFilterMode.HIDE || settings.nsfwAgeConfirmed) {
                                    scope.launch { preferences.setNsfwFilter(mode) }
                                } else {
                                    pendingNsfwMode = mode
                                }
                            },
                            label = { Text(stringResource(when (mode) {
                                NsfwFilterMode.HIDE -> R.string.settings_nsfw_hide
                                NsfwFilterMode.WARNING -> R.string.settings_nsfw_warning
                                NsfwFilterMode.SHOW -> R.string.settings_nsfw_show
                            })) }
                        )
                    }
                }
            }

            pendingNsfwMode?.let { targetMode ->
                AlertDialog(
                    onDismissRequest = { pendingNsfwMode = null },
                    title = { Text(stringResource(R.string.settings_age_confirmation)) },
                    text = { Text(stringResource(R.string.settings_age_confirmation_description)) },
                    confirmButton = {
                        Button(onClick = {
                            scope.launch { preferences.setNsfwFilter(targetMode, ageConfirmed = true) }
                            pendingNsfwMode = null
                        }) { Text(stringResource(R.string.settings_age_confirm)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingNsfwMode = null }) { Text(stringResource(R.string.settings_cancel)) }
                    }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 3a. Video Feed Relays (Custom Content Sources)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings_relays_count, settings.relays.size), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_video_relays_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            settings.relays.forEach { relay ->
                val st = relayStates[relay.url] ?: RelayConnectionState.DISCONNECTED
                val dotColor = when (st) {
                    RelayConnectionState.CONNECTED -> RelayEmerald
                    RelayConnectionState.CONNECTING -> RelayAmber
                    RelayConnectionState.ERROR -> LiveCrimson
                    RelayConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                    Spacer(Modifier.width(10.dp))
                    Text(relay.url, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            scope.launch {
                                preferences.setRelays(settings.relays.filterNot { it.url == relay.url })
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.settings_remove_relay))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newRelayUrl,
                    onValueChange = { newRelayUrl = it },
                    placeholder = { Text("wss://relay.example.com") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val url = newRelayUrl.trim()
                        val isLocalTest = allowLocalhostMedia && url.startsWith("ws://localhost:")
                        if (url.startsWith("wss://") || isLocalTest) {
                            scope.launch {
                                val updated = settings.relays + RelayConfig(url, url.substringAfter("://"))
                                preferences.setRelays(updated.distinctBy { it.url })
                                newRelayUrl = ""
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.settings_add_relay))
                }
            }
            var restoringRelays by remember { mutableStateOf(false) }
            var relayRestoreFailed by remember { mutableStateOf(false) }
            var relayRestoreNote by remember { mutableStateOf<String?>(null) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        restoringRelays = true
                        relayRestoreFailed = false
                        if (!account.isLoggedIn) {
                            relayRestoreFailed = true
                            relayRestoreNote = context.getString(R.string.settings_relays_signin)
                        } else {
                            onRestoreRelays().fold(
                                onSuccess = { relayRestoreNote = context.getString(R.string.settings_relays_restored, it.size) },
                                onFailure = {
                                    relayRestoreFailed = true
                                    relayRestoreNote = context.getString(R.string.settings_relays_restore_failed)
                                }
                            )
                        }
                        restoringRelays = false
                    }
                },
                enabled = !restoringRelays,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_relays_restore))
            }
            relayRestoreNote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Only offered when there was nothing to read: the defaults are a fallback, not a second way to reset.
            if (relayRestoreFailed) {
                TextButton(
                    onClick = {
                        scope.launch {
                            preferences.setRelays(DefaultNosTubeConfig.DEFAULT_RELAYS)
                            relayRestoreFailed = false
                            relayRestoreNote = context.getString(R.string.settings_relays_defaults_set)
                        }
                    }
                ) {
                    Text(stringResource(R.string.settings_relays_defaults))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 3b. Personal NIP-65 Inbox & Outbox Relays (kind 10002)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings_nip65_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_nip65_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!account.isLoggedIn) {
                Text(
                    stringResource(R.string.settings_nip65_signin),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (nip65Draft.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_nip65_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    nip65Draft.forEachIndexed { idx, relay ->
                        val st = relayStates[relay.url] ?: RelayConnectionState.DISCONNECTED
                        val dotColor = when (st) {
                            RelayConnectionState.CONNECTED -> RelayEmerald
                            RelayConnectionState.CONNECTING -> RelayAmber
                            RelayConnectionState.ERROR -> LiveCrimson
                            RelayConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                                Spacer(Modifier.width(10.dp))
                                Text(relay.url, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (account.canSign) {
                                    IconButton(
                                        onClick = {
                                            nip65Draft = nip65Draft.filterIndexed { i, _ -> i != idx }
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.settings_remove_relay))
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.padding(start = 19.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = relay.read,
                                    enabled = account.canSign,
                                    onClick = {
                                        val nextRead = !relay.read
                                        if (nextRead || relay.write) {
                                            nip65Draft = nip65Draft.mapIndexed { i, r ->
                                                if (i == idx) r.copy(read = nextRead) else r
                                            }
                                        }
                                    },
                                    label = { Text(stringResource(R.string.settings_nip65_inbox)) }
                                )
                                FilterChip(
                                    selected = relay.write,
                                    enabled = account.canSign,
                                    onClick = {
                                        val nextWrite = !relay.write
                                        if (nextWrite || relay.read) {
                                            nip65Draft = nip65Draft.mapIndexed { i, r ->
                                                if (i == idx) r.copy(write = nextWrite) else r
                                            }
                                        }
                                    },
                                    label = { Text(stringResource(R.string.settings_nip65_outbox)) }
                                )
                            }
                        }
                    }
                }
                if (account.canSign) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newNip65RelayUrl,
                            onValueChange = { newNip65RelayUrl = it },
                            placeholder = { Text("wss://relay.damus.io") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val normalized = OutboxRouter.normalizeRelayUrl(newNip65RelayUrl, allowLocalWs = false)
                                if (normalized != null && nip65Draft.none { it.url == normalized }) {
                                    nip65Draft = nip65Draft + RelayConfig(
                                        url = normalized,
                                        name = normalized.substringAfter("://"),
                                        read = true,
                                        write = true
                                    )
                                    newNip65RelayUrl = ""
                                }
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.settings_add_relay))
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                nip65Publishing = true
                                nip65Note = null
                                onPublishNip65Relays(nip65Draft).fold(
                                    onSuccess = { published ->
                                        nip65Draft = published
                                        nip65Note = context.getString(R.string.settings_nip65_published, published.size)
                                    },
                                    onFailure = { err ->
                                        nip65Note = err.message ?: context.getString(R.string.settings_nip65_publish_failed)
                                    }
                                )
                                nip65Publishing = false
                            }
                        },
                        enabled = !nip65Publishing && nip65Draft.isNotEmpty() && nip65Draft != ownNip65Relays,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.settings_nip65_publish))
                    }
                }
                nip65Note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 3c. Private Relays (Personal / Self-hosted / Local Citrine)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings_private_relays_title, settings.privateRelays.size), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.settings_private_relays_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            settings.privateRelays.forEach { url ->
                val st = relayStates[url] ?: RelayConnectionState.DISCONNECTED
                val dotColor = when (st) {
                    RelayConnectionState.CONNECTED -> RelayEmerald
                    RelayConnectionState.CONNECTING -> RelayAmber
                    RelayConnectionState.ERROR -> LiveCrimson
                    RelayConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.outline
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                    Spacer(Modifier.width(10.dp))
                    Text(url, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            scope.launch {
                                preferences.setPrivateRelays(settings.privateRelays.filterNot { it == url })
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.settings_remove_private_relay))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newPrivateRelayUrl,
                    onValueChange = { newPrivateRelayUrl = it },
                    placeholder = { Text(stringResource(R.string.settings_private_relays_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val normalized = OutboxRouter.normalizeRelayUrl(newPrivateRelayUrl, allowLocalWs = true)
                        if (normalized != null) {
                            scope.launch {
                                preferences.setPrivateRelays((settings.privateRelays + normalized).distinct())
                                newPrivateRelayUrl = ""
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.settings_add_private_relay))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 4. Blossom Servers
            Text(stringResource(R.string.settings_blossom_servers), style = MaterialTheme.typography.titleMedium)
            // Same dot as relays: probed on open and whenever the list changes (no persistent connection to watch).
            val blossomReachable = remember { mutableStateMapOf<String, Boolean>() }
            LaunchedEffect(settings.blossomServers.map { it.url }) {
                settings.blossomServers.forEach { srv ->
                    launch { blossomReachable[srv.url] = blossomProbe(srv.url) }
                }
            }
            settings.blossomServers.forEach { srv ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (blossomReachable[srv.url]) {
                        true -> RelayEmerald
                        false -> LiveCrimson
                        null -> RelayAmber
                    }
                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                    Spacer(Modifier.width(10.dp))
                    Text(srv.url, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            scope.launch {
                                preferences.setBlossomServers(settings.blossomServers.filterNot { it.url == srv.url })
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.settings_remove_server))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newBlossomUrl,
                    onValueChange = { newBlossomUrl = it },
                    placeholder = { Text("https://blossom.example.com") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val url = newBlossomUrl.trim().trimEnd('/')
                        val isLocalTest = allowLocalhostMedia && url.startsWith("http://localhost:")
                        if (url.startsWith("https://") || isLocalTest) {
                            scope.launch {
                                val updated = settings.blossomServers + BlossomServerConfig(url, url.substringAfter("://"))
                                preferences.setBlossomServers(updated.distinctBy { it.url })
                                newBlossomUrl = ""
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.settings_add_blossom_server))
                }
            }
            var restoringBlossom by remember { mutableStateOf(false) }
            var blossomRestoreFailed by remember { mutableStateOf(false) }
            var blossomRestoreNote by remember { mutableStateOf<String?>(null) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        restoringBlossom = true
                        blossomRestoreFailed = false
                        if (!account.isLoggedIn) {
                            blossomRestoreFailed = true
                            blossomRestoreNote = context.getString(R.string.settings_blossom_signin)
                        } else {
                            onRestoreBlossomServers().fold(
                                onSuccess = { blossomRestoreNote = context.getString(R.string.settings_blossom_restored, it.size) },
                                onFailure = {
                                    blossomRestoreFailed = true
                                    blossomRestoreNote = context.getString(R.string.settings_blossom_restore_failed)
                                }
                            )
                        }
                        restoringBlossom = false
                    }
                },
                enabled = !restoringBlossom,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_blossom_restore))
            }
            blossomRestoreNote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (blossomRestoreFailed) {
                TextButton(
                    onClick = {
                        scope.launch {
                            preferences.setBlossomServers(DefaultNosTubeConfig.DEFAULT_BLOSSOM_SERVERS)
                            blossomRestoreFailed = false
                            blossomRestoreNote = context.getString(R.string.settings_blossom_defaults_set)
                        }
                    }
                ) {
                    Text(stringResource(R.string.settings_blossom_defaults))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_auto_clean_expired),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.autoCleanExpired,
                    onCheckedChange = { enabled -> scope.launch { preferences.setAutoCleanExpired(enabled) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = ProjectionVermilion)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 5. NWC Wallet Connect & Disk Cache
            Text(stringResource(R.string.settings_wallet), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = nwcInput,
                onValueChange = { nwcInput = it },
                placeholder = { Text("nostr+walletconnect://…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { scope.launch { preferences.setNwcUri(nwcInput) } }
            ) {
                Text(stringResource(R.string.settings_save_wallet))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(stringResource(R.string.settings_cache), style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val mb = cacheBytes / (1024f * 1024f)
                Text(
                    text = stringResource(R.string.settings_video_cache, "%.1f".format(mb)),
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumeralStyle)
                )
                OutlinedButton(
                    onClick = {
                        MediaCacheProvider.clearCache(context)
                        cacheBytes = MediaCacheProvider.cacheSizeBytes(context)
                    }
                ) {
                    Text(stringResource(R.string.settings_clear))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val thumbMb = thumbCacheBytes / (1024f * 1024f)
                Text(
                    text = stringResource(R.string.settings_thumbnail_cache, "%.1f".format(thumbMb)),
                    style = MaterialTheme.typography.bodyMedium.merge(TabularNumeralStyle)
                )
                OutlinedButton(
                    onClick = {
                        app.clearThumbnailCache()
                        thumbCacheBytes = app.thumbnailCacheSizeBytes()
                    }
                ) {
                    Text(stringResource(R.string.settings_clear))
                }
            }
        }
    }
}
