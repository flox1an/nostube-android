package be.nostu.android.clip.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.ConfirmRequest
import be.nostu.android.clip.ExportResult
import be.nostu.android.clip.clipString
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatDuration
import be.nostu.android.clip.formatNumber
import java.io.File

@UnstableApi
@Composable
fun ResultScreen(vm: ClipStudioViewModel, onPublish: () -> Unit) {
    val context = LocalContext.current
    val result = vm.result ?: return
    val published = vm.publish.published

    val player = remember(result.file) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(result.file)))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    BackHandler { vm.backToEditor() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    this.player = player
                    setOnClickListener { if (player.isPlaying) player.pause() else player.play() }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
            GlyphButton(Icons.AutoMirrored.Rounded.ArrowBack, ct("result.back")) { vm.backToEditor() }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                .navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 48.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(ct("result.title"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, style = labelStyle.copy(fontSize = 22.sp))
            Text("${formatDuration(result.durationSeconds)} · ${formatNumber(result.file.length() / 1048576.0, 1)} MB · MP4", style = labelStyle.copy(color = Muted, fontSize = 13.sp))
            Pill(
                if (published != null) ct("nostr.published") else ct("nostr.action"),
                primary = true, icon = Icons.Rounded.CloudUpload, modifier = Modifier.fillMaxWidth(),
            ) { onPublish() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Pill(ct("result.share"), icon = Icons.Rounded.Share, modifier = Modifier.weight(1f)) { share(context, result, vm) }
                Pill(ct("result.save"), icon = Icons.Rounded.Download, modifier = Modifier.weight(1f)) { saveToGallery(context, result, vm) }
            }
            Text(
                ct("result.new"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable {
                    vm.confirm = ConfirmRequest("result.newTitle", clipString(context, "result.newText"), "result.new") { vm.newVideo() }
                }.padding(10.dp),
            )
        }
        ClipToastHost(vm, Modifier.align(Alignment.TopCenter))
    }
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
