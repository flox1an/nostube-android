package be.nostu.android.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.data.repository.ProfileChangedElsewhere
import be.nostu.android.data.repository.VideoRepository
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private enum class ImageSlot { Picture, Banner }

/** Edits the signed-in user's kind 0 profile; avatar and banner upload straight to the first Blossom upload server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorScreen(
    pubkey: String,
    repository: VideoRepository,
    blossomClient: BlossomClient,
    signerManager: SignerManager,
    blossomServers: List<BlossomServerConfig>,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember(pubkey) { mutableStateOf<ProfileMetadata?>(null) }
    // created_at of the version the form was filled from (0 = no profile existed); guards against clobbering newer edits.
    var baseCreatedAt by remember(pubkey) { mutableStateOf(0L) }
    var loading by remember(pubkey) { mutableStateOf(true) }
    var loadFailed by remember(pubkey) { mutableStateOf(false) }
    var loadAttempt by remember(pubkey) { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf<ImageSlot?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    var showErrors by remember { mutableStateOf(false) }

    LaunchedEffect(pubkey, loadAttempt) {
        loading = true
        loadFailed = false
        repository.fetchOwnProfile().fold(
            onSuccess = {
                profile = it ?: ProfileMetadata(pubkey = pubkey)
                baseCreatedAt = it?.updatedAt ?: 0L
            },
            // No empty form on failure: saving it would wipe a real profile we just couldn't load.
            onFailure = { loadFailed = true }
        )
        loading = false
    }

    fun upload(uri: Uri, slot: ImageSlot) {
        val server = blossomServers.firstOrNull { it.uploadEnabled }
        if (server == null) {
            message = R.string.profile_edit_no_upload_server
            return
        }
        uploading = slot
        message = null
        scope.launch {
            blossomClient.uploadUri(
                context.contentResolver, uri,
                context.contentResolver.getType(uri) ?: "image/jpeg",
                server.url, { signerManager.signEvent(it) }, pubkey
            ).fold(
                onSuccess = { blob ->
                    profile = profile?.let { if (slot == ImageSlot.Picture) it.copy(picture = blob.url) else it.copy(banner = blob.url) }
                },
                onFailure = { message = R.string.profile_edit_upload_failed }
            )
            uploading = null
        }
    }

    val picturePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) upload(uri, ImageSlot.Picture)
    }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) upload(uri, ImageSlot.Banner)
    }
    val imagesOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    fun invalid(key: String, value: String?) = showErrors && !repository.isValidProfileField(key, value.orEmpty())

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.profile_edit_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.profile_edit_back))
                }
            },
            actions = {
                TextButton(
                    enabled = profile != null && !loading && !saving && uploading == null,
                    onClick = {
                        val current = profile ?: return@TextButton
                        showErrors = true
                        val valid = listOf("picture" to current.picture, "banner" to current.banner, "website" to current.website,
                            "nip05" to current.nip05, "lud16" to current.lud16)
                            .all { (k, v) -> repository.isValidProfileField(k, v.orEmpty()) }
                        if (!valid) return@TextButton
                        saving = true
                        message = null
                        scope.launch {
                            repository.publishProfile(current, baseCreatedAt).fold(
                                onSuccess = { onSaved() },
                                onFailure = {
                                    message = if (it is ProfileChangedElsewhere) R.string.profile_edit_changed_elsewhere else R.string.profile_edit_save_failed
                                }
                            )
                            saving = false
                        }
                    }
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.profile_edit_save))
                }
            }
        )
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            loadFailed -> Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(R.string.profile_edit_load_failed))
                TextButton(onClick = { loadAttempt++ }) { Text(stringResource(R.string.profile_edit_retry)) }
            }
            profile != null -> {
                val current = profile!!
                val enabled = !saving && uploading == null
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Banner with the avatar overlapping its lower edge; both tap to pick and upload.
                    Box(Modifier.fillMaxWidth().height(176.dp)) {
                        Box(
                            Modifier.fillMaxWidth().height(128.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(enabled = enabled) { bannerPicker.launch(imagesOnly) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (!current.banner.isNullOrBlank()) {
                                AsyncImage(current.banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            ImageSlotBadge(uploading == ImageSlot.Banner, stringResource(R.string.profile_edit_choose_banner))
                        }
                        Box(
                            Modifier.align(Alignment.BottomStart).offset(x = 16.dp).size(96.dp).clip(CircleShape)
                                .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable(enabled = enabled) { picturePicker.launch(imagesOnly) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (!current.picture.isNullOrBlank()) {
                                AsyncImage(current.picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                            ImageSlotBadge(uploading == ImageSlot.Picture, stringResource(R.string.profile_edit_choose_picture))
                        }
                    }

                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        ProfileEditorField(current.displayName, { profile = current.copy(displayName = it) }, R.string.profile_edit_display_name, enabled)
                        ProfileEditorField(current.name, { profile = current.copy(name = it) }, R.string.profile_edit_name, enabled)
                        ProfileEditorField(current.about, { profile = current.copy(about = it) }, R.string.profile_edit_about, enabled, singleLine = false)
                        ProfileEditorField(current.website, { profile = current.copy(website = it) }, R.string.profile_edit_website, enabled,
                            error = invalid("website", current.website), errorText = R.string.profile_edit_invalid_url)
                        ProfileEditorField(current.nip05, { profile = current.copy(nip05 = it) }, R.string.profile_edit_nip05, enabled,
                            error = invalid("nip05", current.nip05), errorText = R.string.profile_edit_invalid_address)
                        ProfileEditorField(current.lud16, { profile = current.copy(lud16 = it) }, R.string.profile_edit_lud16, enabled,
                            error = invalid("lud16", current.lud16), errorText = R.string.profile_edit_invalid_address)
                        ProfileEditorField(current.picture, { profile = current.copy(picture = it) }, R.string.profile_edit_picture, enabled,
                            error = invalid("picture", current.picture), errorText = R.string.profile_edit_invalid_url)
                        ProfileEditorField(current.banner, { profile = current.copy(banner = it) }, R.string.profile_edit_banner, enabled,
                            error = invalid("banner", current.banner), errorText = R.string.profile_edit_invalid_url)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageSlotBadge(uploading: Boolean, description: String) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        if (uploading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
        else Icon(Icons.Rounded.PhotoCamera, contentDescription = description, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ProfileEditorField(
    value: String?,
    onValueChange: (String) -> Unit,
    label: Int,
    enabled: Boolean,
    singleLine: Boolean = true,
    error: Boolean = false,
    errorText: Int = R.string.profile_edit_invalid_url
) {
    OutlinedTextField(
        value = value.orEmpty(),
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        isError = error,
        supportingText = if (error) ({ Text(stringResource(errorText)) }) else null
    )
}
