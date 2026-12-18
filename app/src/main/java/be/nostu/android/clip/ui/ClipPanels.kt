package be.nostu.android.clip.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatShapes
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.clip.ClipOverlays
import be.nostu.android.clip.LOOKS
import be.nostu.android.clip.MOTIONS
import be.nostu.android.clip.OVERLAY_ALIGNS
import be.nostu.android.clip.OVERLAY_ANIMATIONS
import be.nostu.android.clip.OVERLAY_BLENDS
import be.nostu.android.clip.OVERLAY_STYLES
import be.nostu.android.clip.TEMPLATES
import be.nostu.android.clip.TRANSITIONS
import be.nostu.android.clip.ct
import be.nostu.android.clip.lookById
import be.nostu.android.util.ignoringErrors

private enum class StyleTab(val key: String) { Colour("style.colour"), Motion("style.motion"), Template("style.template") }

/**
 * 3-tab Style panel (Farbe / Bewegung / Vorlage) mirroring mobile-video-pwa openStylePanel.
 */
@Composable
fun StylePanel(
    title: String,
    look: String,
    strength: Float,
    exposure: Float,
    motion: String,
    motionStrength: Float,
    frame: Bitmap?,
    onPickLook: (String) -> Unit,
    onPickMotion: (String) -> Unit,
    onPickTemplate: (String) -> Unit,
    onChange: (strength: Float?, exposure: Float?, motionStrength: Float?, final: Boolean) -> Unit,
    onAll: () -> Unit,
    onClose: () -> Unit,
) {
    var tab by remember { mutableStateOf(StyleTab.Colour) }
    var liveStrength by remember(look, strength) { mutableFloatStateOf(strength) }
    var liveExposure by remember(look, exposure) { mutableFloatStateOf(exposure) }
    var liveMotionStrength by remember(motion, motionStrength) { mutableFloatStateOf(motionStrength) }

    ClipPanel(onClose) {
        PanelHeader(title, onClose) {
            TextButton(onClick = onAll) { Text(ct("panel.all"), color = RecordRedText, fontWeight = FontWeight.SemiBold) }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Veil).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StyleTab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (tab == t) RecordRed else Color.Transparent)
                        .clickable { tab = t }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ct(t.key), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }

        when (tab) {
            StyleTab.Colour -> {
                if (look != "normal") {
                    SliderRow(
                        ct("panel.strength"), liveStrength * 100, 0f..100f, "${(liveStrength * 100).toInt()}",
                        { liveStrength = it / 100; onChange(liveStrength, null, null, false) },
                        { onChange(liveStrength, null, null, true) },
                    )
                }
                if (lookById(look).curve > 0f) {
                    SliderRow(
                        ct("panel.exposure"), liveExposure * 100, -100f..100f,
                        "${if (liveExposure > 0) "+" else ""}${(liveExposure * 100).toInt()}",
                        { liveExposure = it / 100; onChange(null, liveExposure, null, false) },
                        { onChange(null, liveExposure, null, true) },
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(LOOKS) { l -> LookTile(l, frame, l.id == look, ct("look.${l.id}")) { onPickLook(l.id) } }
                }
            }

            StyleTab.Motion -> {
                if (motion != "none") {
                    SliderRow(
                        ct("panel.strength"), liveMotionStrength * 100, 0f..100f, "${(liveMotionStrength * 100).toInt()}",
                        { liveMotionStrength = it / 100; onChange(null, null, liveMotionStrength, false) },
                        { onChange(null, null, liveMotionStrength, true) },
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(MOTIONS) { m ->
                        val selected = m == motion
                        Column(
                            Modifier.width(64.dp).clickable { onPickMotion(m) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                Modifier.size(62.dp, 88.dp).clip(RoundedCornerShape(10.dp)).background(Raised)
                                    .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (frame != null) {
                                    Image(frame.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                                }
                                Text(
                                    motionGlyph(m),
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                ct("motion.$m"),
                                style = labelStyle.copy(shadow = null, color = if (selected) Color.White else Muted),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            StyleTab.Template -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(TEMPLATES) { tpl ->
                        val l = lookById(tpl.look)
                        val selected = look == tpl.look && motion == tpl.motion
                        LookTile(l, frame, selected, ct("template.${tpl.id}")) {
                            onPickTemplate(tpl.id)
                            tab = StyleTab.Colour
                        }
                    }
                }
                Text(ct("style.templateHint"), color = Muted, fontSize = 12.sp)
            }
        }
    }
}

private fun motionGlyph(id: String): String = when (id) {
    "none" -> "—"
    "zoomin" -> "⊕"
    "zoomout" -> "⊖"
    "punch" -> "◉"
    "pulse" -> "◎"
    "slide" -> "→"
    "drop" -> "↓"
    "swing" -> "↻"
    "shake" -> "≈"
    "whip" -> "»"
    "blur" -> "◌"
    "glitch" -> "⚡"
    "vhs" -> "▤"
    "chroma" -> "◈"
    "pixelate" -> "▦"
    "flash" -> "✦"
    "strobe" -> "✧"
    else -> "•"
}

/** Transition picker between two clips (Cut, Wipe, Slide, Zoom, Dissolve, Flash, Glitch). */
@Composable
fun TransitionPanel(
    current: String,
    frame: Bitmap?,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    ClipPanel(onClose) {
        PanelHeader(ct("transition.title"), onClose)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(TRANSITIONS) { kind ->
                val selected = kind == current
                Column(
                    Modifier.width(66.dp).clickable { onPick(kind) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(62.dp, 88.dp).clip(RoundedCornerShape(10.dp)).background(Raised)
                            .border(if (selected) 2.dp else 0.dp, if (selected) RecordRed else Color.Transparent, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (kind == "none") {
                            Icon(Icons.Rounded.ContentCut, null, tint = Color.White, modifier = Modifier.size(26.dp))
                        } else {
                            if (frame != null) {
                                Image(frame.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                            }
                            Text(
                                when (kind) {
                                    "whip" -> "»"
                                    "slide" -> "↑"
                                    "zoom" -> "⊕"
                                    "dissolve" -> "◐"
                                    "flash" -> "✦"
                                    "glitch" -> "⚡"
                                    else -> "•"
                                },
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Text(
                        ct("transition.$kind"),
                        style = labelStyle.copy(shadow = null, color = if (selected) Color.White else Muted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(ct("transition.hint"), color = Muted, fontSize = 12.sp)
    }
}

enum class TextEditorTab(val key: String, val icon: ImageVector) {
    Font("text.tabFont", Icons.Rounded.TextFields),
    Color("text.tabColor", Icons.Rounded.ColorLens),
    Style("text.tabStyle", Icons.Rounded.FormatShapes),
    Blend("text.tabBlend", Icons.Rounded.Contrast),
    Motion("text.tabMotion", Icons.Rounded.AutoAwesome),
}

data class TextDraft(
    val text: String,
    val style: String,
    val color: String,
    val background: String,
    val font: String,
    val blend: String,
    val animation: String,
    val align: String,
    val opacity: Float,
)

/**
 * Full-screen inline text editor: keeps the 9:16 video stage completely visible in the center
 * for live GLSL font/blend preview while docking a sleek inline input + 5-tab tray directly
 * above the keyboard via [imePadding].
 */
@Composable
fun TextPanel(
    initial: TextDraft,
    initialTab: TextEditorTab = TextEditorTab.Font,
    isNew: Boolean,
    onPreview: (TextDraft) -> Unit = {},
    onSave: (TextDraft) -> Unit,
    onRemove: () -> Unit,
    onClose: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var tab by remember { mutableStateOf(initialTab) }
    var editingBackground by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val textField = rememberTextFieldState(initialText = draft.text)

    fun update(block: (TextDraft) -> TextDraft) {
        val next = block(draft)
        draft = next
        onPreview(next)
    }

    LaunchedEffect(textField) {
        snapshotFlow { textField.text.toString() }.collect { value ->
            val limited = value.take(120)
            if (limited != value) textField.setTextAndPlaceCursorAtEnd(limited)
            if (limited != draft.text) update { it.copy(text = limited) }
        }
    }
    LaunchedEffect(draft.text) {
        if (textField.text.toString() != draft.text) {
            textField.setTextAndPlaceCursorAtEnd(draft.text)
        }
    }

    LaunchedEffect(Unit) {
        onPreview(draft)
        if (isNew || initialTab == TextEditorTab.Font) {
            ignoringErrors { focusRequester.requestFocus() }
        }
    }

    fun finish() {
        keyboard?.hide()
        val trimmed = draft.text.trim()
        if (trimmed.isNotEmpty()) onSave(draft.copy(text = trimmed))
        else if (!isNew) onRemove()
        onClose()
    }

    val usesBackground = draft.style in listOf("box", "highlighter", "outline", "frosted")

    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.16f))
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Clean opaque top bar replacing the editor header (zero overlap)
            Row(
                Modifier.fillMaxWidth()
                    .background(Color.Black)
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isNew) {
                    GlyphButton(Icons.Rounded.Delete, ct("text.remove"), tint = RecordRedText) {
                        keyboard?.hide()
                        onRemove()
                        onClose()
                    }
                } else {
                    TextButton(onClick = { keyboard?.hide(); onClose() }) {
                        Text(ct("cancel"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.weight(1f))
                Pill(ct("done"), primary = true) { finish() }
            }

            // Open transparent stage area: tap to toggle focus / see live GLSL text on video
            Box(
                Modifier.weight(1f).fillMaxWidth().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                ) {
                    ignoringErrors { focusRequester.requestFocus() }
                    keyboard?.show()
                },
            )

            // Compact bottom dock right above the IME keyboard
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(Color(0xE80C0C0E))
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Sleek inline BasicTextField rendered in the active font
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Veil)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (draft.text.isEmpty()) {
                        Text(
                            ct("text.placeholder"),
                            color = Muted,
                            fontSize = 16.sp,
                            fontFamily = ClipOverlays.composeFontFamily(draft.font),
                        )
                    }
                    BasicTextField(
                        state = textField,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 16.sp,
                            fontFamily = ClipOverlays.composeFontFamily(draft.font),
                        ),
                        cursorBrush = SolidColor(RecordRed),
                        lineLimits = TextFieldLineLimits.MultiLine(1, 2),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )
                }

                // 5-tab icon switcher
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Veil).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextEditorTab.entries.forEach { t ->
                        val active = tab == t
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (active) RecordRed else Color.Transparent)
                                .clickable {
                                    tab = t
                                    if (t != TextEditorTab.Font) keyboard?.hide()
                                }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(t.icon, ct(t.key), tint = if (active) Color.White else Muted, modifier = Modifier.size(15.dp))
                            Text(
                                ct(t.key),
                                color = if (active) Color.White else Muted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Active tab single-tray content
                when (tab) {
                    TextEditorTab.Font -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ClipOverlays.FONTS) { spec ->
                                val selected = draft.font == spec.id
                                Box(
                                    Modifier.height(40.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) RecordRed else Raised)
                                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                                        .clickable { update { it.copy(font = spec.id) } }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        spec.label,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontFamily = ClipOverlays.composeFontFamily(spec.id),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    TextEditorTab.Color -> {
                        if (usesBackground) {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Veil).padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val fg = Color(ClipOverlays.parseColorSafe(draft.color, android.graphics.Color.WHITE))
                                val bg = Color(ClipOverlays.parseColorSafe(draft.background, android.graphics.Color.BLACK))
                                ColorTargetChip(ct("text.letters"), fg, !editingBackground, Modifier.weight(1f)) { editingBackground = false }
                                ColorTargetChip(ct("text.bgColor"), bg, editingBackground, Modifier.weight(1f)) { editingBackground = true }
                            }
                        }
                        val activeHex = if (editingBackground && usesBackground) draft.background else draft.color
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items(ClipOverlays.TEXT_COLORS) { hex ->
                                val swatch = Color(ClipOverlays.parseColorSafe(hex, android.graphics.Color.WHITE))
                                val selected = activeHex.equals(hex, ignoreCase = true)
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(swatch)
                                        .border(if (selected) 3.dp else 1.dp, if (selected) RecordRed else Color.White.copy(alpha = 0.4f), CircleShape)
                                        .clickable {
                                            if (editingBackground && usesBackground) update { it.copy(background = hex) }
                                            else update { it.copy(color = hex) }
                                        },
                                )
                            }
                        }
                        SliderRow(
                            ct("text.opacity"), draft.opacity * 100f, 15f..100f, "${(draft.opacity * 100).toInt()}%",
                            { v -> update { it.copy(opacity = (v / 100f).coerceIn(0.15f, 1f)) } },
                            {},
                        )
                    }

                    TextEditorTab.Style -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(OVERLAY_STYLES) { s ->
                                val selected = draft.style == s
                                Box(
                                    Modifier.height(38.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) RecordRed else Raised)
                                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                                        .clickable {
                                            update { it.copy(style = s) }
                                            if (s == "plain" || s == "neon") editingBackground = false
                                        }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(ct("text.$s"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Veil).padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OVERLAY_ALIGNS.forEach { a ->
                                val selected = draft.align == a
                                val icon = when (a) {
                                    "left" -> Icons.AutoMirrored.Rounded.FormatAlignLeft
                                    "right" -> Icons.AutoMirrored.Rounded.FormatAlignRight
                                    else -> Icons.Rounded.FormatAlignCenter
                                }
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) RecordRed else Color.Transparent)
                                        .clickable { update { it.copy(align = a) } }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(icon, a, tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    TextEditorTab.Blend -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(OVERLAY_BLENDS) { b ->
                                val selected = draft.blend == b
                                Box(
                                    Modifier.height(38.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) RecordRed else Raised)
                                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                                        .clickable { update { it.copy(blend = b) } }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(ct("blend.$b"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                        Text(ct("blend.hint"), color = Muted, fontSize = 11.sp)
                    }

                    TextEditorTab.Motion -> {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(OVERLAY_ANIMATIONS) { anim ->
                                val selected = draft.animation == anim
                                Box(
                                    Modifier.height(38.dp).clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) RecordRed else Raised)
                                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                                        .clickable { update { it.copy(animation = anim) } }
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(ct("anim.$anim"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact Blend / Motion / Opacity panel for Sticker & Image overlays. */
@Composable
fun OverlayEffectsPanel(
    blend: String,
    animation: String,
    opacity: Float,
    onChange: (blend: String, animation: String, opacity: Float) -> Unit,
    onClose: () -> Unit,
) {
    var curBlend by remember(blend) { mutableStateOf(blend) }
    var curAnim by remember(animation) { mutableStateOf(animation) }
    var curOpacity by remember(opacity) { mutableFloatStateOf(opacity) }

    ClipPanel(onClose = onClose) {
        PanelHeader(ct("overlay.effects"), onClose = onClose)
        Text(ct("text.tabBlend"), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(OVERLAY_BLENDS) { b ->
                val selected = curBlend == b
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (selected) RecordRed else Raised)
                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                        .clickable { curBlend = b; onChange(curBlend, curAnim, curOpacity) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ct("blend.$b"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text(ct("text.tabMotion"), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(OVERLAY_ANIMATIONS.filterNot { it == "typewriter" }) { a ->
                val selected = curAnim == a
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (selected) RecordRed else Raised)
                        .border(1.dp, if (selected) Color.White else Veil, RoundedCornerShape(10.dp))
                        .clickable { curAnim = a; onChange(curBlend, curAnim, curOpacity) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ct("anim.$a"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        SliderRow(
            ct("text.opacity"), curOpacity * 100f, 15f..100f, "${(curOpacity * 100).toInt()}%",
            { v -> curOpacity = (v / 100f).coerceIn(0.15f, 1f); onChange(curBlend, curAnim, curOpacity) },
            {},
        )
    }
}

@Composable
private fun ColorTargetChip(label: String, dot: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) RecordRed else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(dot).border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 24-emoji sticker picker grid. */
@Composable
fun StickerPanel(onPick: (String) -> Unit, onClose: () -> Unit) {
    ClipPanel(onClose) {
        PanelHeader(ct("sticker"), onClose)
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            contentPadding = PaddingValues(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().height(210.dp),
        ) {
            items(ClipOverlays.STICKERS) { emoji ->
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Veil)
                        .clickable { onPick(emoji); onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 26.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
