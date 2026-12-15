package be.nostu.android.clip.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import be.nostu.android.clip.ClipEvent
import be.nostu.android.clip.ClipMedia
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.ClipUploader
import be.nostu.android.clip.ExportResult
import be.nostu.android.clip.PublishFields
import be.nostu.android.clip.PublishedInfo
import be.nostu.android.clip.UploadFailure
import be.nostu.android.clip.clipString
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatDuration
import be.nostu.android.clip.formatNumber
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.PublishRelaysException
import be.nostu.android.core.nostr.RelayPublishResult
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.data.local.OwnUpload
import be.nostu.android.data.repository.VideoRepository
import be.nostu.android.ui.components.BlurHashDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val EXPIRATIONS = listOf(86400L to "nostr.oneDay", 604800L to "nostr.oneWeek", 2592000L to "nostr.thirtyDays", 7776000L to "nostr.ninetyDays")

/**
 * Publish step of the NosTube upload flow (replaces Clip's separate result page + publish sheet).
 * The film renders in the background while the user fills in the post; Publish waits for the render if needed.
 * The preview card opens a fullscreen player so the finished film can be checked before posting.
 */
@UnstableApi
@Composable
fun PublishScreen(
    vm: ClipStudioViewModel,
    account: AccountState,
    blossomServers: List<BlossomServerConfig>,
    blossomClient: BlossomClient,
    signerManager: SignerManager,
    videoRepository: VideoRepository,
    onOpenSettings: () -> Unit,
    onDone: (VideoItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = vm.publish.fields
    val result = vm.result?.takeIf { vm.resultIsCurrent }
    val exporting = vm.exporting
    val published = vm.publish.published

    var title by remember { mutableStateOf(saved?.title ?: "") }
    var description by remember { mutableStateOf(saved?.description ?: "") }
    val tags = remember { mutableStateListOf<String>().apply { addAll(saved?.tags ?: emptyList()) } }
    var tagInput by remember { mutableStateOf("") }
    var hasWarning by remember { mutableStateOf(saved?.contentWarning != null) }
    var warningReason by remember { mutableStateOf(saved?.contentWarning ?: "") }
    var hasExpiration by remember { mutableStateOf((saved?.expiresIn ?: 0L) > 0) }
    var expiresIn by remember { mutableStateOf(saved?.expiresIn?.takeIf { it > 0 } ?: 86400L) }
    val usable = blossomServers.filter { it.uploadEnabled }
    val selected = remember {
        mutableStateListOf<String>().apply {
            val previous = vm.publish.targets?.filter { t -> usable.any { it.url == t } }
            addAll(if (!previous.isNullOrEmpty()) previous else usable.take(1).map { it.url })
        }
    }

    var busy by remember { mutableStateOf(false) }
    var publishConfirmed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var transferPhase by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var titleError by remember { mutableStateOf(false) }
    var previewOpen by remember { mutableStateOf(false) }
    val issues = remember { mutableStateListOf<String>() }

    // Rendering or uploading must not be interrupted by the screen turning off.
    val view = LocalView.current
    DisposableEffect(exporting != null || busy) {
        view.keepScreenOn = exporting != null || busy
        onDispose { view.keepScreenOn = false }
    }

    BackHandler(enabled = !busy && published == null) {
        if (previewOpen) previewOpen = false else vm.backToEditor()
    }

    fun addTags() {
        ClipEvent.parseTags(tagInput).forEach { if (it !in tags) tags += it }
        tagInput = ""
    }

    fun submit() {
        val pubkey = account.pubkeyHex ?: return
        if (busy || selected.isEmpty()) return
        if (title.isBlank()) { titleError = true; return }
        addTags()
        val fields = PublishFields(title, description, tags.toList(), if (hasWarning) warningReason else null, if (hasExpiration) expiresIn else 0L)
        vm.publish.fields = fields
        val servers = selected.toList()
        vm.publish.targets = servers
        busy = true
        publishConfirmed = false
        issues.clear()
        status = null
        scope.launch {
            var stage = "render"
            try {
                // The film may still be rendering: wait for it instead of making the user tap again.
                if (vm.result?.takeIf { vm.resultIsCurrent } == null) {
                    transferPhase = "export.title"
                    if (vm.exporting == null) vm.export()
                    snapshotFlow { vm.exporting to vm.exportFailed }.filter { (e, failed) -> e == null || failed }.first()
                }
                val film = vm.result?.takeIf { vm.resultIsCurrent } ?: throw IllegalStateException("render failed")
                stage = "upload"
                val key = pubkey + servers.joinToString("|")
                if (vm.publish.upload?.first != key) {
                    progress = null
                    transferPhase = "nostr.uploadPreparing"
                    val (thumb, blurhash) = withContext(Dispatchers.IO) { thumbnailWithBlurhash(context, film) }
                    val upload = ClipUploader.upload(
                        context.contentResolver, blossomClient, signerManager, pubkey, film.file, thumb, blurhash, servers,
                        onProgress = { phase, p -> transferPhase = if (phase == "thumbnail") "nostr.thumbnailUpload" else "nostr.videoUpload"; progress = p },
                        onFailure = { failure -> issues += describe(context, failure) },
                    )
                    thumb?.delete()
                    vm.publish.upload = key to upload
                }
                progress = null
                transferPhase = null
                stage = "sign"
                status = "nostr.signing"
                val draft = ClipEvent.build(pubkey, vm.publish.identifier, fields, vm.publish.upload!!.second, film.width, film.height, film.durationSeconds)
                stage = "publish"
                status = "nostr.publishing"
                val outcome = videoRepository.publishPreparedVideo(draft) { 
                    publishConfirmed = true
                    status = "nostr.publishedWaiting"
                }.getOrThrow()
                outcome.relayFailures.forEach { issues += relayIssue(context, it) }
                val uploaded = vm.publish.upload!!.second
                videoRepository.recordOwnUpload(
                    OwnUpload(
                        eventId = outcome.item.id,
                        coord = "${outcome.item.kind}:${outcome.item.pubkey}:${outcome.item.dTag}",
                        title = outcome.item.title,
                        sha256 = uploaded.sha256,
                        servers = uploaded.servers,
                        imageSha256 = uploaded.imageSha256,
                        imageServer = uploaded.imageServer,
                        expiresAt = if (fields.expiresIn > 0) draft.createdAt + fields.expiresIn else 0L,
                        createdAt = draft.createdAt,
                    )
                )
                vm.publish.published = PublishedInfo(outcome.item, outcome.relayCount, outcome.relayFailures)
                status = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val relayFailure = e as? PublishRelaysException
                status = when {
                    e is UploadFailure && e.code == "sanitizeFailed" -> "nostr.sanitizeFailed"
                    stage == "render" -> "export.failed"
                    stage == "publish" && relayFailure != null -> "nostr.noRelayConfirmed"
                    stage == "publish" -> "nostr.publishFailed"
                    stage == "sign" -> "nostr.signFailed"
                    else -> "nostr.uploadFailed"
                }
                relayFailure?.responses?.forEach { issues += relayIssue(context, it) }
            } finally {
                busy = false
                transferPhase = null
                progress = null
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Icons.AutoMirrored.Rounded.ArrowBack, ct("result.back"), enabled = !busy && published == null) { vm.backToEditor() }
            Text(ct(if (published != null) "nostr.published" else "nostr.action"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp))
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PreviewCard(vm, result, onOpen = { previewOpen = true })

            if (!account.canSign) {
                Text(ct("nostr.signInToPublish"), color = Muted, fontSize = 14.sp)
                Pill(ct("nostr.connect"), primary = true, modifier = Modifier.fillMaxWidth()) { onOpenSettings() }
            } else if (published != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(52.dp).background(RecordRed, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                }
                Text(ct("nostr.publishedNote", "count" to published.relays), color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                issues.forEach { Text(it, color = RecordRedText, fontSize = 12.sp) }
                Pill(ct("nostr.done"), primary = true, modifier = Modifier.fillMaxWidth()) { onDone(published.video) }
            } else {
                Text(ct("nostr.account", "name" to (account.npub?.let { "${it.take(12)}…${it.takeLast(6)}" } ?: "")), color = Muted, fontSize = 13.sp)
                status?.let { Text(if (it == "export.failed") clipString(context, it, "reason" to "").replace(Regex("\\s+"), " ") else ct(it), color = if (it.endsWith("Failed") || it.endsWith("failed")) RecordRedText else Muted, fontSize = 14.sp) }
                issues.forEach { Text(it, color = RecordRedText, fontSize = 12.sp) }

                val colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = RecordRed, unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    cursorColor = RecordRed, focusedLabelColor = Muted, unfocusedLabelColor = Muted, errorBorderColor = RecordRedText,
                )
                OutlinedTextField(title, { title = it.take(120); titleError = false }, label = { Text(ct("nostr.videoTitle")) }, singleLine = true, enabled = !busy, isError = titleError, supportingText = if (titleError) ({ Text(ct("nostr.titleRequired"), color = RecordRedText) }) else null, colors = colors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(2000) }, label = { Text(ct("nostr.description")) }, minLines = 2, maxLines = 5, enabled = !busy, colors = colors, modifier = Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ct("nostr.tags"), color = Muted, fontSize = 13.sp)
                    if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        tags.forEach { tag ->
                            Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Veil).clickable(enabled = !busy) { tags.remove(tag) }.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tag, fontSize = 13.sp, color = Color.White); Text("×", color = Muted, fontSize = 13.sp)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(tagInput, { v -> if (v.endsWith(",") || v.endsWith(" ")) { tagInput = v; addTags() } else tagInput = v.take(200) }, placeholder = { Text(ct("nostr.tagsHint"), color = Muted) }, singleLine = true, enabled = !busy, colors = colors, modifier = Modifier.weight(1f))
                        TextButton(onClick = { addTags() }, enabled = !busy) { Text(ct("nostr.addTag"), color = RecordRedText, fontWeight = FontWeight.SemiBold) }
                    }
                }
                ToggleRow(ct("nostr.contentWarning"), hasWarning, !busy) { hasWarning = it }
                if (hasWarning) OutlinedTextField(warningReason, { warningReason = it.take(120) }, label = { Text(ct("nostr.warningReason")) }, singleLine = true, enabled = !busy, colors = colors, modifier = Modifier.fillMaxWidth())
                ToggleRow(ct("nostr.enableExpiration"), hasExpiration, !busy) { hasExpiration = it }
                if (hasExpiration) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        EXPIRATIONS.forEach { (seconds, key) ->
                            Text(ct(key), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.dp)).background(if (expiresIn == seconds) RecordRed else Veil).clickable(enabled = !busy) { expiresIn = seconds }.padding(horizontal = 4.dp, vertical = 8.dp))
                        }
                    }
                    Text(ct("nostr.expirationNote"), color = Muted, fontSize = 12.sp)
                }
                Text(ct("nostr.public"), color = Muted, fontSize = 12.sp)

                Text("${ct("nostr.uploadTargets")} ${ct("nostr.selectedServers", "count" to selected.size)}", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                usable.forEach { server ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { if (server.url in selected) selected.remove(server.url) else selected.add(server.url) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(server.url in selected, { if (it) selected.add(server.url) else selected.remove(server.url) }, enabled = !busy, colors = CheckboxDefaults.colors(checkedColor = RecordRed))
                        Text(server.url.substringAfter("://"), color = Color.White, fontSize = 14.sp)
                    }
                }

                if (busy) {
                    transferPhase?.let { Text(ct(it), color = Muted, fontSize = 13.sp) }
                    val p = if (transferPhase == "export.title") vm.exporting?.progress else progress
                    if (p != null) {
                        LinearProgressIndicator(progress = { p }, color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())
                        Text(formatNumber(p * 100.0, 0) + " %", color = Muted, fontSize = 12.sp)
                    } else LinearProgressIndicator(color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())
                }

                Pill(ct(if (busy) { if (publishConfirmed) "nostr.publishedWaiting" else "nostr.waitingPublish" } else "nostr.submit"), primary = true, modifier = Modifier.fillMaxWidth(), enabled = !busy && selected.isNotEmpty()) { submit() }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Pill(ct("result.share"), icon = Icons.Rounded.Share, modifier = Modifier.weight(1f), enabled = result != null && !busy) { result?.let { share(context, it, vm) } }
                    Pill(ct("result.save"), icon = Icons.Rounded.Download, modifier = Modifier.weight(1f), enabled = result != null && !busy) { result?.let { saveToGallery(context, it, vm) } }
                }
            }
        }
        Box(Modifier.navigationBarsPadding())
    }

    if (previewOpen && result != null) FullscreenPreview(result) { previewOpen = false }
    ClipToastHost(vm)
}

/** Poster frame of the current edit; shows render progress, then opens the fullscreen preview when ready. */
@UnstableApi
@Composable
private fun PreviewCard(vm: ClipStudioViewModel, result: ExportResult?, onOpen: () -> Unit) {
    val poster = remember(vm.project.segments.firstOrNull()?.id) {
        val first = vm.project.segments.firstOrNull()
        first?.let { seg -> vm.sources[seg.sourceId]?.let { ClipMedia.frameAt(it.file, seg.start, 480) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier.height(168.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)).background(Raised)
                .clickable(enabled = result != null, onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            poster?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                if (result != null) Icon(Icons.Rounded.PlayArrow, ct("preview.open"), tint = Color.White, modifier = Modifier.size(28.dp))
                else androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val exporting = vm.exporting
            when {
                result != null -> {
                    Text(ct("result.title"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("${formatDuration(result.durationSeconds)} · ${formatNumber(result.file.length() / 1048576.0, 1)} MB", color = Muted, fontSize = 13.sp)
                    Text(ct("preview.hint"), color = Muted, fontSize = 12.sp)
                }
                vm.exportFailed -> {
                    Text(clipString(LocalContext.current, "export.failed", "reason" to "").replace(Regex("\\s+"), " "), color = RecordRedText, fontSize = 13.sp)
                    Pill(ct("camera.retry"), modifier = Modifier.width(140.dp)) { vm.retryExport() }
                }
                else -> {
                    Text(ct("export.title"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    val p = exporting?.progress ?: 0f
                    LinearProgressIndicator(progress = { p }, color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())
                    Text("${(p * 100).toInt()} % · ${ct("export.keepOpen")}", color = Muted, fontSize = 12.sp)
                }
            }
        }
    }
}

/** The rendered film, edge to edge and looping, exactly as it will be posted. Tap toggles play/pause. */
@UnstableApi
@Composable
private fun FullscreenPreview(result: ExportResult, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember(result.file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(result.file)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                        setOnClickListener { if (player.isPlaying) player.pause() else player.play() }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
                GlyphButton(Icons.Rounded.Close, ct("close"), onClick = onClose)
            }
        }
    }
}

/** Feed thumbnail: a frame at ~0.5s, capped at 720px tall, plus a BlurHash from a 32px copy for instant placeholders. */
private fun thumbnailWithBlurhash(context: Context, film: ExportResult): Pair<File?, String?> {
    val frame = ClipMedia.frameAt(film.file, minOf(0.5, film.durationSeconds / 2), maxHeight = 720) ?: return null to null
    val file = File(ClipMedia.cacheDir(context), "thumb-${System.nanoTime()}.jpg")
    file.outputStream().use { frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }
    val small = android.graphics.Bitmap.createScaledBitmap(frame, 32, (32 * frame.height / frame.width).coerceAtLeast(1), true)
    val px = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
    return file to BlurHashDecoder.encode(px, small.width, small.height, componentsX = 3, componentsY = 4)
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = RecordRed, checkedThumbColor = Color.White))
    }
}

private fun describe(context: Context, f: UploadFailure): String {
    val host = runCatching { Uri.parse(f.server).host }.getOrNull() ?: f.server
    val reason = clipString(context, "nostr.${f.code}", "status" to (f.status ?: ""))
    val file = clipString(context, if (f.phase == "thumbnail") "nostr.previewImage" else "nostr.videoFile")
    return clipString(context, "nostr.uploadIssue", "server" to host, "file" to file, "reason" to reason) + (f.detail?.let { " · $it" } ?: "")
}

private fun relayIssue(context: Context, result: RelayPublishResult): String {
    val host = runCatching { Uri.parse(result.relayUrl).host }.getOrNull() ?: result.relayUrl
    return clipString(context, "nostr.relayPublishIssue", "server" to host, "reason" to (result.message ?: "rejected"))
}

private fun fileName(): String = "clip-${java.text.SimpleDateFormat("yyyyMMddHHmm", java.util.Locale.US).format(java.util.Date())}.mp4"

private fun share(context: Context, result: ExportResult, vm: ClipStudioViewModel) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.clipfiles", result.file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        vm.showToast(clipString(context, "result.shareFailed"))
    }
}

private fun saveToGallery(context: Context, result: ExportResult, vm: ClipStudioViewModel) {
    try {
        val name = fileName()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Clip")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert failed")
            resolver.openOutputStream(uri)?.use { out -> result.file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "Clip").apply { mkdirs() }
            result.file.copyTo(File(dir, name), overwrite = true)
        }
        vm.showToast(clipString(context, "result.saving"))
    } catch (_: Exception) {
        vm.showToast(clipString(context, "export.failed", "reason" to "").replace(Regex("\\s+"), " "))
    }
}
