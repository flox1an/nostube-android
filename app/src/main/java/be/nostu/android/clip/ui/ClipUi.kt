package be.nostu.android.clip.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.clip.ClipStudioViewModel
import be.nostu.android.clip.LOOKS
import be.nostu.android.clip.Look
import be.nostu.android.clip.ct
import be.nostu.android.clip.lookById
import be.nostu.android.ui.components.NostubeSlider
import kotlinx.coroutines.delay
import kotlin.math.hypot

val RecordRed = Color(0xFFFE2C55)
val RecordRedText = Color(0xFFFF5C7A)
val Ground = Color.Black
val Raised = Color(0xFF1C1C1E)
val Veil = Color.White.copy(alpha = 0.14f)
val Muted = Color.White.copy(alpha = 0.66f)

private val glyphShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 2f), 4f)
val labelStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, shadow = glyphShadow)

// ── Looks as Compose colour filters (viewfinder and filter tiles; export and editor use the exact GL shader) ──

private fun lookColorMatrix(look: Look, strength: Float): ColorMatrix {
    val k = strength.coerceIn(0f, 1f)
    val keep = 1f - look.fade * k
    val a = FloatArray(20)
    for (r in 0 until 3) {
        for (c in 0 until 3) {
            val identity = if (r == c) 1f else 0f
            a[r * 5 + c] = (k * look.m[r * 3 + c] + (1 - k) * identity) * keep
        }
        a[r * 5 + 4] = ((k * look.o[r]) * keep + look.fade * k) * 255f
    }
    a[18] = 1f
    return ColorMatrix(a)
}

/** Colours the content like [look]; vignette is added by [LookVignette]. */
fun Modifier.lookFilter(look: Look, strength: Float): Modifier =
    if (look.id == "normal" || strength <= 0f) this
    else this.drawWithContent {
        drawIntoCanvas { canvas ->
            val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(lookColorMatrix(look, strength)) }
            canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            drawContent()
            canvas.restore()
        }
    }

fun Modifier.lookVignette(look: Look, strength: Float): Modifier =
    if (look.vignette <= 0f || strength <= 0f) this
    else this.drawWithContent {
        drawContent()
        val radius = hypot(size.width, size.height) / 2f
        drawRect(
            Brush.radialGradient(
                0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = (look.vignette * strength * 0.95f).coerceIn(0f, 1f)),
                center = center, radius = radius,
            ),
        )
    }

// ── Buttons ──────────────────────────────────────────────────────────────────

@Composable
fun GlyphButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Color.White, size: Dp = 44.dp, iconSize: Dp = 26.dp, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = tint, modifier = Modifier.size(iconSize)) }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val tint = when { danger -> RecordRedText; on -> RecordRed; else -> Color.White }
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else 0.35f).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
        Text(label, style = labelStyle.copy(color = if (danger) RecordRedText else Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, primary: Boolean = false, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).clip(RoundedCornerShape(999.dp)).background(if (primary) RecordRed else Veil)
            .clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else 0.5f).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ── Panels, toast, dialogs ───────────────────────────────────────────────────

/** A panel over the lower part of the screen. Tapping the scrim above it closes it so the picture stays visible. */
@Composable
fun ClipPanel(onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(Color(0xEB0C0C0E))
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
fun PanelHeader(title: String, onClose: () -> Unit, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        extra()
        GlyphButton(Icons.Rounded.Check, ct("done"), tint = RecordRed, onClick = onClose)
    }
}

/** Slider row: label, slider, value. onChange fires while dragging, onFinish once on release. */
@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit, onFinish: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(92.dp))
        NostubeSlider(
            value = value, onValueChange = onChange, onValueChangeFinished = onFinish, valueRange = range, modifier = Modifier.weight(1f).systemGestureExclusion(),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = RecordRed, inactiveTrackColor = Veil),
        )
        Text(valueText, color = Muted, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
    }
}

@Composable
fun LookTile(look: Look, frame: android.graphics.Bitmap?, selected: Boolean, label: String, onClick: () -> Unit) {
    Column(Modifier.width(62.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(62.dp, 88.dp).clip(RoundedCornerShape(10.dp)).background(Raised)
                .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(10.dp)),
        ) {
            if (frame != null) {
                Image(
                    frame.asImageBitmap(), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().lookFilter(look, 1f).lookVignette(look, 1f),
                )
            }
        }
        Text(label, style = labelStyle.copy(shadow = null, color = if (selected) Color.White else Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Filter panel shared by camera and editor. [onChange] gets (strength, exposure, final). */
@Composable
fun LookPanel(
    title: String,
    look: String,
    strength: Float,
    exposure: Float,
    frame: android.graphics.Bitmap?,
    onPick: (String) -> Unit,
    onChange: (Float, Float, Boolean) -> Unit,
    onAll: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var liveStrength by remember(look, strength) { mutableFloatStateOf(strength) }
    var liveExposure by remember(look, exposure) { mutableFloatStateOf(exposure) }
    ClipPanel(onClose) {
        PanelHeader(title, onClose) {
            if (onAll != null) TextButton(onClick = onAll) { Text(ct("panel.all"), color = RecordRedText, fontWeight = FontWeight.SemiBold) }
        }
        if (look != "normal") SliderRow(ct("panel.strength"), liveStrength * 100, 0f..100f, "${liveStrength.times(100).toInt()}", { liveStrength = it / 100; onChange(liveStrength, liveExposure, false) }, { onChange(liveStrength, liveExposure, true) })
        if (lookById(look).curve > 0f) SliderRow(ct("panel.exposure"), liveExposure * 100, -100f..100f, "${if (liveExposure > 0) "+" else ""}${liveExposure.times(100).toInt()}", { liveExposure = it / 100; onChange(liveStrength, liveExposure, false) }, { onChange(liveStrength, liveExposure, true) })
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(LOOKS) { l -> LookTile(l, frame, l.id == look, ct("look.${l.id}")) { onPick(l.id) } }
        }
    }
}

@Composable
fun ClipToastHost(vm: ClipStudioViewModel, modifier: Modifier = Modifier) {
    val toast = vm.toast
    LaunchedEffect(toast?.id) { if (toast != null) { delay(if (toast.action != null) 5000 else 3200); vm.clearToast() } }
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(toast != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            val shown = remember { toast }
            val t = toast ?: shown
            if (t != null) Row(
                Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(14.dp)).background(Raised).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(t.text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f, fill = false))
                if (t.action != null) Text(
                    t.action, color = RecordRedText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { t.run?.invoke(); vm.clearToast() },
                )
            }
        }
    }
}

@Composable
fun ClipConfirmHost(vm: ClipStudioViewModel) {
    val request = vm.confirm ?: return
    AlertDialog(
        onDismissRequest = { vm.confirm = null },
        containerColor = Raised,
        title = { Text(ct(request.titleKey), color = Color.White, fontWeight = FontWeight.Bold) },
        text = { Text(request.text, color = Muted) },
        confirmButton = { TextButton(onClick = { vm.confirm = null; request.onConfirm() }) { Text(ct(request.confirmKey), color = RecordRedText, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { vm.confirm = null }) { Text(ct("cancel"), color = Color.White) } },
    )
}
