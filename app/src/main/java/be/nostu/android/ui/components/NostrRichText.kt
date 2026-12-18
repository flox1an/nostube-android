package be.nostu.android.ui.components
import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import be.nostu.android.core.nostr.Nip19
import be.nostu.android.core.nostr.NostrEntity
import be.nostu.android.core.nostr.NostrKinds
import be.nostu.android.core.nostr.ProfileMetadata
import be.nostu.android.core.nostr.VideoItem
import be.nostu.android.ui.theme.NostubeViolet
import be.nostu.android.util.ignoringErrors

private val RICH_TOKEN_REGEX = Regex(
    """(nostr:(?:npub1|nprofile1|note1|nevent1|naddr1)[a-z0-9]{20,}|https?://[^\s<>()]+)""" ,
    RegexOption.IGNORE_CASE
)

private val VIDEO_KINDS = setOf(
    NostrKinds.VIDEO_HORIZONTAL,
    NostrKinds.VIDEO_VERTICAL,
    NostrKinds.VIDEO_HORIZONTAL_LEGACY,
    NostrKinds.VIDEO_VERTICAL_LEGACY
)

/**
 * Renders Nostr text (comments, descriptions) with:
 * - Clickable `@DisplayName` profile mentions for `nostr:npub1…` / `nostr:nprofile1…`
 * - Clickable content links for `nostr:nevent1…`, `nostr:naddr1…`, `nostr:note1…`
 * - Clickable `http(s)://` URLs
 */
@Composable
fun NostrRichText(
    text: String,
    profiles: Map<String, ProfileMetadata>,
    videosById: Map<String, VideoItem> = emptyMap(),
    videosByCoord: Map<String, VideoItem> = emptyMap(),
    onProfileClick: (String) -> Unit,
    onContentEntityClick: (NostrEntity) -> Unit,
    onRequestProfile: ((String) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
    color: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val nostrVideoLabel = stringResource(R.string.richtext_nostr_video)

    // Automatically request missing mentioned profiles so `@npub…` resolves to `@DisplayName`
    val mentionedPubkeys = remember(text) { Nip19.extractMentionedPubkeys(text) }
    LaunchedEffect(mentionedPubkeys) {
        if (onRequestProfile != null) {
            mentionedPubkeys.forEach { pk ->
                if (!profiles.containsKey(pk)) {
                    onRequestProfile(pk)
                }
            }
        }
    }

    val mentionLinkStyle = TextLinkStyles(
        style = SpanStyle(
            color = NostubeViolet,
            fontWeight = FontWeight.SemiBold
        )
    )
    val contentLinkStyle = TextLinkStyles(
        style = SpanStyle(
            color = NostubeViolet,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.Underline
        )
    )

    val annotated = remember(text, profiles, videosById, videosByCoord, nostrVideoLabel) {
        buildAnnotatedString {
            var cursor = 0
            for (match in RICH_TOKEN_REGEX.findAll(text)) {
                val start = match.range.first
                val end = match.range.last + 1
                if (start > cursor) {
                    append(text.substring(cursor, start))
                }
                val rawToken = match.value
                // Trim trailing sentence punctuation on URLs
                val token = if (rawToken.startsWith("http", ignoreCase = true)) {
                    rawToken.trimEnd('.', ',', ';', '!', '?', ')')
                } else {
                    rawToken
                }
                val trimmedSuffix = rawToken.removePrefix(token)

                if (token.startsWith("nostr:", ignoreCase = true)) {
                    when (val entity = Nip19.decodeEntity(token)) {
                        is NostrEntity.Profile -> {
                            val name = profiles[entity.pubkey]?.bestName ?: Nip19.shortNpub(entity.pubkey)
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "profile:${entity.pubkey}",
                                    styles = mentionLinkStyle,
                                    linkInteractionListener = { onProfileClick(entity.pubkey) }
                                )
                            ) {
                                append("@$name")
                            }
                        }

                        is NostrEntity.Event -> {
                            val localVideo = videosById[entity.eventId]
                            val label = when {
                                localVideo != null -> "▶ ${localVideo.title}"
                                entity.kind in VIDEO_KINDS -> nostrVideoLabel
                                else -> "↗ ${entity.rawBech32.take(12)}…"
                            }
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "event:${entity.eventId}",
                                    styles = contentLinkStyle,
                                    linkInteractionListener = { onContentEntityClick(entity) }
                                )
                            ) {
                                append(label)
                            }
                        }

                        is NostrEntity.Address -> {
                            val coord = "${entity.kind}:${entity.pubkey}:${entity.identifier}"
                            val localVideo = videosByCoord[coord]
                            val label = when {
                                localVideo != null -> "▶ ${localVideo.title}"
                                entity.kind in VIDEO_KINDS -> nostrVideoLabel
                                else -> "↗ ${entity.identifier.ifBlank { entity.rawBech32.take(12) + "…" }}"
                            }
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "addr:$coord",
                                    styles = contentLinkStyle,
                                    linkInteractionListener = { onContentEntityClick(entity) }
                                )
                            ) {
                                append(label)
                            }
                        }

                        null -> append(token)
                    }
                } else {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = "url:$token",
                            styles = contentLinkStyle,
                            linkInteractionListener = {
                                ignoringErrors { uriHandler.openUri(token) }
                            }
                        )
                    ) {
                        append(token.removePrefix("https://").removePrefix("http://").take(42).let {
                            if (token.removePrefix("https://").removePrefix("http://").length > 42) "$it…" else it
                        })
                    }
                }

                if (trimmedSuffix.isNotEmpty()) append(trimmedSuffix)
                cursor = end
            }
            if (cursor < text.length) {
                append(text.substring(cursor))
            }
        }
    }

    Text(
        text = annotated,
        style = style.copy(color = color),
        modifier = modifier
    )
}
