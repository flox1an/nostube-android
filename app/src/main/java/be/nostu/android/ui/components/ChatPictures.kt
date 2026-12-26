package be.nostu.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.nostu.android.R
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.chatImageHost
import be.nostu.android.core.nostr.chatImageLinks
import be.nostu.android.core.nostr.isTrustedChatAuthor
import be.nostu.android.core.nostr.withoutChatImageLinks
import coil3.compose.AsyncImage

private val PICTURE_HEIGHT = 140.dp
private val PICTURE_MAX_WIDTH = 260.dp

/** Picture links in a message, shown below the trimmed text. */
@Composable
fun ChatPictures(
    content: String,
    authorPubkey: String,
    viewerPubkey: String?,
    hostPubkey: String?,
    followedPubkeys: Set<String>,
    trustScore: Double?,
    setting: ChatImages,
    modifier: Modifier = Modifier
) {
    if (setting == ChatImages.OFF) return
    val links = remember(content) { chatImageLinks(content) }
    if (links.isEmpty()) return

    val atOnce = isTrustedChatAuthor(
        setting = setting,
        authorPubkey = authorPubkey,
        viewerPubkey = viewerPubkey,
        hostPubkey = hostPubkey,
        followedPubkeys = followedPubkeys,
        score = trustScore
    )
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        links.forEach { link ->
            ChatPicture(link = link, visibleAtOnce = atOnce)
        }
    }
}

/** The text with picture links removed when [setting] is not OFF. */
fun chatMessageText(content: String, setting: ChatImages): String {
    if (setting == ChatImages.OFF) return content
    val links = chatImageLinks(content)
    return if (links.isEmpty()) content else withoutChatImageLinks(content, links)
}

@Composable
private fun ChatPicture(link: String, visibleAtOnce: Boolean) {
    var revealed by remember(link) { mutableStateOf(false) }
    var failed by remember(link) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    if (!visibleAtOnce && !revealed) {
        TextButton(onClick = { revealed = true }) {
            Text(
                text = stringResource(R.string.chat_show_image, chatImageHost(link)),
                style = MaterialTheme.typography.labelSmall
            )
        }
        return
    }

    if (failed) {
        Text(
            text = link,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable { uriHandler.openUri(link) }
                .padding(vertical = 2.dp)
        )
        return
    }

    Box(
        modifier = Modifier
            .height(PICTURE_HEIGHT)
            .widthIn(max = PICTURE_MAX_WIDTH)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { uriHandler.openUri(link) }
    ) {
        AsyncImage(
            model = link,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            onError = { failed = true },
            modifier = Modifier.height(PICTURE_HEIGHT)
        )
    }
}
