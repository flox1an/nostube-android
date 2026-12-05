package be.nostu.android.clip.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import be.nostu.android.clip.ClipEvent
import be.nostu.android.clip.ClipMedia
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.ClipUploader
import be.nostu.android.clip.PublishFields
import be.nostu.android.clip.PublishedInfo
import be.nostu.android.clip.UploadFailure
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatNumber
import be.nostu.android.core.nostr.AccountState
import be.nostu.android.core.nostr.BlossomClient
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.SignerManager
import be.nostu.android.data.repository.VideoRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val EXPIRATIONS = listOf(86400L to "nostr.oneDay", 604800L to "nostr.oneWeek", 2592000L to "nostr.thirtyDays", 7776000L to "nostr.ninetyDays")

/**
 * Publish sheet: title, tags, content warning, expiry, Blossom destinations, then upload → sign → publish.
 * Mirrors Clip's openNostrSheet, with the signer coming from NosTube's account (local key or Amber).
 */
@UnstableApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublishSheet(
    vm: ClipStudioViewModel,
    account: AccountState,
    blossomServers: List<BlossomServerConfig>,
    blossomClient: BlossomClient,
    signerManager: SignerManager,
    videoRepository: VideoRepository,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = vm.publish.fields
    val result = vm.result ?: return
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
    var closable by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var transferPhase by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var titleError by remember { mutableStateOf(false) }
    val issues = remember { mutableStateListOf<String>() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
        issues.clear()
        status = null
        scope.launch {
            var stage = "upload"
            try {
                val key = pubkey + servers.joinToString("|")
                if (vm.publish.upload?.first != key) {
                    progress = null
                    transferPhase = "nostr.uploadPreparing"
                    val thumb = withContext(Dispatchers.IO) {
                        ClipMedia.frameAt(result.file, minOf(0.5, result.durationSeconds / 2))?.let { frame ->
                            File(ClipMedia.cacheDir(context), "thumb-${System.nanoTime()}.jpg").also { f -> f.outputStream().use { frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) } }
                        }
                    }
                    val upload = ClipUploader.upload(
                        context.contentResolver, blossomClient, signerManager, pubkey, result.file, thumb, servers,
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
                val draft = ClipEvent.build(pubkey, vm.publish.identifier, fields, vm.publish.upload!!.second, result.width, result.height, result.durationSeconds)
                stage = "publish"
                status = "nostr.publishing"
                closable = false
                val outcome = videoRepository.publishPreparedVideo(draft).getOrThrow()
                vm.publish.published = PublishedInfo("https://nostu.be/v/${outcome.item.naddrOrNevent}", outcome.relayCount)
                status = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = when (stage) { "publish" -> "nostr.publishFailed"; "sign" -> "nostr.signFailed"; else -> "nostr.uploadFailed" }
            } finally {
                busy = false
                closable = true
                transferPhase = null
                progress = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (closable) onDismiss() },
        sheetState = sheetState,
        containerColor = Raised,
        contentColor = Color.White,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(ct(if (published != null) "nostr.published" else "nostr.action"), fontSize = 20.sp, fontWeight = FontWeight.Bold)

            if (!account.canSign) {
                Text(ct("nostr.scan").let { "Sign in with Amber or a Nostr key in Settings to publish." }, color = Muted, fontSize = 14.sp)
                Pill(ct("nostr.connect"), primary = true, modifier = Modifier.fillMaxWidth()) { onOpenSettings() }
            } else if (published != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(52.dp).background(RecordRed, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
                }
                Text(ct("nostr.publishedNote", "count" to published.relays), color = Muted, fontSize = 14.sp)
                Pill(ct("nostr.view"), primary = true, modifier = Modifier.fillMaxWidth()) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(published.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                Pill(ct("nostr.done"), modifier = Modifier.fillMaxWidth()) { onDismiss() }
            } else {
                Text(ct("nostr.account", "name" to (account.npub?.let { "${it.take(12)}…${it.takeLast(6)}" } ?: "")), color = Muted, fontSize = 13.sp)
                status?.let { Text(ct(it), color = if (it.endsWith("Failed")) RecordRedText else Muted, fontSize = 14.sp) }
                issues.forEach { Text(it, color = RecordRedText, fontSize = 12.sp) }

                val colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = RecordRed, unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                    cursorColor = RecordRed, focusedLabelColor = Muted, unfocusedLabelColor = Muted, errorBorderColor = RecordRedText,
                )
                OutlinedTextField(title, { title = it.take(120); titleError = false }, label = { Text(ct("nostr.videoTitle")) }, singleLine = true, enabled = !busy, isError = titleError, supportingText = if (titleError) ({ Text(ct("nostr.titleRequired"), color = RecordRedText) }) else null, colors = colors, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(2000) }, label = { Text(ct("nostr.description")) }, minLines = 2, maxLines = 5, enabled = !busy, colors = colors, modifier = Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(ct("nostr.tags"), color = Muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        tags.forEach { tag ->
                            Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Veil).clickable(enabled = !busy) { tags.remove(tag) }.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tag, fontSize = 13.sp); Text("×", color = Muted, fontSize = 13.sp)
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
                            Text(ct(key), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false).clip(RoundedCornerShape(999.dp)).background(if (expiresIn == seconds) RecordRed else Veil).clickable(enabled = !busy) { expiresIn = seconds }.padding(horizontal = 10.dp, vertical = 8.dp))
                        }
                    }
                    Text(ct("nostr.expirationNote"), color = Muted, fontSize = 12.sp)
                }
                Text(ct("nostr.public"), color = Muted, fontSize = 12.sp)

                Text("${ct("nostr.uploadTargets")} ${ct("nostr.selectedServers", "count" to selected.size)}", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                usable.forEach { server ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy && vm.publish.published == null) { if (server.url in selected) selected.remove(server.url) else selected.add(server.url) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(server.url in selected, { if (it) selected.add(server.url) else selected.remove(server.url) }, enabled = !busy, colors = CheckboxDefaults.colors(checkedColor = RecordRed))
                        Text(server.url.removePrefix("https://"), fontSize = 14.sp)
                    }
                }

                if (busy && transferPhase != null) {
                    Text(ct(transferPhase!!), color = Muted, fontSize = 13.sp)
                    val p = progress
                    if (p != null && transferPhase!!.contains("pload")) {
                        LinearProgressIndicator(progress = { p }, color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())
                        Text(formatNumber(p * 100.0, 0) + " %", color = Muted, fontSize = 12.sp)
                    } else LinearProgressIndicator(color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())
                } else if (busy) LinearProgressIndicator(color = RecordRed, trackColor = Veil, modifier = Modifier.fillMaxWidth())

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Pill(ct("cancel"), modifier = Modifier.weight(1f), enabled = closable) { onDismiss() }
                    Pill(ct(if (busy) "nostr.waitingPublish" else "nostr.submit"), primary = true, modifier = Modifier.weight(1f), enabled = !busy && selected.isNotEmpty()) { submit() }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = RecordRed, checkedThumbColor = Color.White))
    }
}

private fun describe(context: android.content.Context, f: UploadFailure): String {
    val host = runCatching { Uri.parse(f.server).host }.getOrNull() ?: f.server
    val reason = be.nostu.android.clip.clipString(context, "nostr.${f.code}", "status" to (f.status ?: ""))
    val file = be.nostu.android.clip.clipString(context, if (f.phase == "thumbnail") "nostr.previewImage" else "nostr.videoFile")
    return be.nostu.android.clip.clipString(context, "nostr.uploadIssue", "server" to host, "file" to file, "reason" to reason) + (f.detail?.let { " · $it" } ?: "")
}
