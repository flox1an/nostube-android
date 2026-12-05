package be.nostu.android.clip.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.clip.AudioSettings
import be.nostu.android.clip.MusicPlayer
import be.nostu.android.clip.MusicTrack
import be.nostu.android.clip.VoiceTake
import be.nostu.android.clip.ct
import be.nostu.android.clip.formatDuration
import kotlin.math.max
import kotlin.math.min

/**
 * Music & Voiceover mix panel shared by camera and editor.
 * Shows beat markers on the waveform, "Auf den Beat schneiden" button, and recorded voiceovers.
 */
@Composable
fun MusicPanel(
    track: MusicTrack?,
    audio: AudioSettings,
    window: Double,
    tip: String?,
    voices: List<VoiceTake> = emptyList(),
    onSyncBeats: (() -> Unit)? = null,
    onRemoveVoice: ((String) -> Unit)? = null,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    onChange: (AudioSettings, Boolean) -> Unit,
    onClose: () -> Unit,
) {
    var live by remember(audio, track?.id) { mutableStateOf(audio) }
    val player = remember(track?.id) { track?.let { runCatching { MusicPlayer(it.file) }.getOrNull() } }
    var listening by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) { onDispose { player?.release() } }

    ClipPanel(onClose) {
        PanelHeader(ct("music"), onClose)
        if (track == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Pill(ct("panel.pickSong"), primary = true, icon = Icons.Rounded.MusicNote, onClick = onPick)
            }
            Text(ct("panel.formats"), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlyphButton(if (listening) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, ct(if (listening) "panel.stopListening" else "panel.listen")) {
                    if (listening) { player?.pause(); listening = false } else { player?.play(live.musicStart); listening = true }
                }
                Column(Modifier.weight(1f)) {
                    Text(track.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatDuration(track.duration), color = Muted, fontSize = 13.sp)
                }
                TextButton(onClick = { player?.pause(); listening = false; onPick() }) { Text(ct("panel.replace"), color = RecordRedText, fontWeight = FontWeight.SemiBold) }
                GlyphButton(Icons.Rounded.Delete, ct("panel.removeMusic"), tint = RecordRedText) { player?.pause(); onRemove() }
            }
            Waveform(track, live.musicStart, window) { start, final ->
                live = live.copy(musicStart = start)
                onChange(live, final)
                if (final) { player?.pause(); listening = false }
            }
            Text("${ct("panel.startAt", "time" to formatDuration(live.musicStart))} · ${ct("panel.moveSection")}", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (onSyncBeats != null && track.beats.isNotEmpty()) {
                Pill(ct("panel.syncBeats"), icon = Icons.Rounded.GraphicEq, modifier = Modifier.fillMaxWidth(), onClick = onSyncBeats)
            }
            SliderRow(ct("panel.original"), live.original * 100, 0f..100f, "${(live.original * 100).toInt()}", { live = live.copy(original = it / 100); onChange(live, false) }, { onChange(live, true) })
            SliderRow(ct("music"), live.music * 100, 0f..100f, "${(live.music * 100).toInt()}", { live = live.copy(music = it / 100); onChange(live, false) }, { onChange(live, true) })
        }

        if (voices.isNotEmpty()) {
            Text(ct("voice"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            SliderRow(ct("volume"), live.voice * 100, 0f..100f, "${(live.voice * 100).toInt()}", { live = live.copy(voice = it / 100); onChange(live, false) }, { onChange(live, true) })
            voices.forEach { v ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Mic, null, tint = RecordRed)
                    Text("${formatDuration(v.at)}–${formatDuration(v.at + v.duration)}", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (onRemoveVoice != null) GlyphButton(Icons.Rounded.Delete, ct("voice.remove"), tint = RecordRedText) { onRemoveVoice(v.id) }
                }
            }
        }
        if (tip != null) Text(tip, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Waveform(track: MusicTrack, start: Double, window: Double, onStart: (Double, Boolean) -> Unit) {
    val limit = max(0.0, track.duration - window)
    val currentStart by rememberUpdatedState(start)
    Canvas(
        Modifier.fillMaxWidth().height(64.dp).systemGestureExclusion().clip(RoundedCornerShape(8.dp)).background(Veil)
            .pointerInput(track.id, limit) {
                var value = 0.0
                detectHorizontalDragGestures(
                    onDragStart = { value = currentStart },
                    onDragEnd = { onStart(value, true) },
                    onDragCancel = { onStart(value, true) },
                ) { change, dx ->
                    change.consume()
                    value = min(limit, max(0.0, value + dx / size.width * track.duration))
                    onStart(value, false)
                }
            },
    ) {
        val n = track.peaks.size
        val slot = size.width / n
        track.peaks.forEachIndexed { i, p ->
            val h = size.height * max(0.06f, p)
            drawRoundRect(Color.White.copy(alpha = 0.55f), Offset(i * slot + slot * 0.2f, (size.height - h) / 2), Size(slot * 0.6f, h), CornerRadius(2f))
        }
        // Beat markers
        track.beats.forEach { beat ->
            val bx = (beat / track.duration).toFloat() * size.width
            drawLine(Color.White.copy(alpha = 0.35f), Offset(bx, 0f), Offset(bx, size.height), strokeWidth = 2f)
        }
        val span = min(1.0, window / track.duration).toFloat()
        val x = (start / track.duration).toFloat() * size.width
        drawRoundRect(RecordRed.copy(alpha = 0.28f), Offset(x, 0f), Size(span * size.width, size.height), CornerRadius(8f))
        drawRoundRect(RecordRed, Offset(x, 0f), Size(span * size.width, size.height), CornerRadius(8f), style = Stroke(4f))
    }
}
