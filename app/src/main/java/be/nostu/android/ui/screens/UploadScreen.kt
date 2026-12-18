package be.nostu.android.ui.screens

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.ui.theme.ProjectionVermilion
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    account: AccountState,
    blossomServers: List<BlossomServerConfig>,
    blossomClient: BlossomClient,
    signerManager: SignerManager,
    videoRepository: VideoRepository,
    onPublished: (VideoItem) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var durationSeconds by remember { mutableLongStateOf(0L) }
    var isShort by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var tagsInput by remember { mutableStateOf("") }
    var contentWarning by remember { mutableStateOf("") }
    var selectedServer by remember(blossomServers) {
        mutableStateOf(blossomServers.firstOrNull()?.url ?: "https://blossom.primal.net")
    }
    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            ignoringErrors {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                retriever.release()
                durationSeconds = durMs / 1000L
                val effectiveH = if (rot == 90 || rot == 270) w else h
                val effectiveW = if (rot == 90 || rot == 270) h else w
                isShort = effectiveH > effectiveW
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.upload_title)) })

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!account.canSign) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.upload_sign_in_required), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.upload_sign_in_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onOpenSettings) {
                            Text(stringResource(R.string.upload_open_settings))
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Icon(Icons.Rounded.VideoLibrary, null)
                Spacer(Modifier.width(10.dp))
                Text(if (selectedUri == null) stringResource(R.string.upload_select_video) else stringResource(R.string.upload_video_selected, durationSeconds))
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.upload_video_title)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(stringResource(R.string.upload_description)) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text(stringResource(R.string.upload_hashtags)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(stringResource(R.string.upload_publish_short), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.upload_short_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = isShort, onCheckedChange = { isShort = it })
            }

            Text(stringResource(R.string.upload_storage_server), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                blossomServers.take(3).forEach { server ->
                    FilterChip(
                        selected = selectedServer == server.url,
                        onClick = { selectedServer = server.url },
                        label = { Text(server.name) }
                    )
                }
            }

            OutlinedTextField(
                value = contentWarning,
                onValueChange = { contentWarning = it },
                label = { Text(stringResource(R.string.upload_content_warning)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (isUploading) {
                LinearProgressIndicator(
                    progress = { uploadProgress },
                    color = ProjectionVermilion,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                onClick = {
                    val uri = selectedUri ?: return@Button
                    val pubkey = account.pubkeyHex ?: return@Button
                    if (title.isBlank()) {
                        statusMessage = context.getString(R.string.upload_enter_title)
                        return@Button
                    }
                    isUploading = true
                    uploadProgress = 0.05f
                    statusMessage = context.getString(R.string.upload_uploading_media, selectedServer)
                    scope.launch {
                        val mime = context.contentResolver.getType(uri) ?: "video/mp4"
                        val uploadRes = blossomClient.uploadUri(
                            contentResolver = context.contentResolver,
                            uri = uri,
                            mimeType = mime,
                            serverUrl = selectedServer,
                            signEvent = { signerManager.signEvent(it) },
                            pubkey = pubkey,
                            onProgress = { uploadProgress = it }
                        )
                        uploadRes.onSuccess { blob ->
                            statusMessage = context.getString(R.string.upload_signing)
                            val tags = tagsInput.split(",", " ").map { it.trim() }.filter { it.isNotEmpty() }
                            val pubRes = videoRepository.publishVideoEvent(
                                title = title,
                                description = description,
                                hashtags = tags,
                                isShort = isShort,
                                blob = blob,
                                thumbnailUrl = null,
                                durationSeconds = durationSeconds,
                                contentWarning = contentWarning.takeIf { it.isNotBlank() }
                            )
                            isUploading = false
                            pubRes.onSuccess { published ->
                                statusMessage = context.getString(R.string.upload_published)
                                selectedUri = null
                                title = ""
                                description = ""
                                onPublished(published)
                            }.onFailure { err ->
                                statusMessage = context.getString(R.string.upload_publish_error, err.message)
                            }
                        }.onFailure { err ->
                            isUploading = false
                            statusMessage = context.getString(R.string.upload_upload_error, err.message)
                        }
                    }
                },
                enabled = account.canSign && selectedUri != null && !isUploading,
                colors = ButtonDefaults.buttonColors(containerColor = ProjectionVermilion),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (isUploading) stringResource(R.string.upload_uploading) else stringResource(R.string.upload_publish))
            }
        }
    }
}
