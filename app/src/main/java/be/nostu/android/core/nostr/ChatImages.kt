package be.nostu.android.core.nostr

import java.net.URI

/** Whose linked pictures are loaded without a click. Mirrors the desktop player. */
enum class ChatImages {
    TRUSTED,
    ALL,
    OFF
}

private const val MAX_IMAGES_PER_MESSAGE = 3
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "apng")
private val WHITESPACE_SPLIT = Regex("\\s+")
private val HORIZONTAL_SPACES = Regex("[ \\t]{2,}")

/** Picture links in a message, deduplicated, at most three. */
fun chatImageLinks(text: String): List<String> {
    val links = mutableListOf<String>()
    for (word in text.split(WHITESPACE_SPLIT)) {
        val link = word
            .trimStart('(', '[', '<', '"', '\'')
            .trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '>', '"', '\'')
        if (isChatImageUrl(link) && link !in links) {
            links.add(link)
            if (links.size == MAX_IMAGES_PER_MESSAGE) break
        }
    }
    return links
}

fun isChatImageUrl(raw: String): Boolean {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return false
    if (uri.host.isNullOrBlank()) return false
    val path = uri.path ?: return false
    val ext = path.substringAfterLast('.', "").lowercase()
    return ext in IMAGE_EXTENSIONS
}

/** The text without the links shown as pictures. */
fun withoutChatImageLinks(text: String, links: List<String>): String {
    if (links.isEmpty()) return text.trim()
    var out = text
    links.sortedByDescending { it.length }.forEach { link ->
        val pattern = Regex("(?<!\\S)" + Regex.escape(link) + "(?=[.,!?;:)\\]>\"']*(?:\\s|$))")
        out = pattern.replace(out, "")
        // Also strip when wrapped in leading punctuation such as (https://...)
        val wrappedPattern = Regex("(?<=\\(|\\[|<|\"|')" + Regex.escape(link) + "(?=[.,!?;:)\\]>\"']*(?:\\s|$))")
        out = wrappedPattern.replace(out, "")
    }
    return out
        .lines()
        .map { line -> line.replace(HORIZONTAL_SPACES, " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

/** Host of a link, shown in the "show picture" button. */
fun chatImageHost(link: String): String =
    runCatching { URI(link).host.orEmpty() }.getOrDefault("")

/** Trust level thresholds match the web/desktop: green >= 0.7, yellow >= 0.4. */
fun isTrustedChatAuthor(
    setting: ChatImages,
    authorPubkey: String,
    viewerPubkey: String?,
    hostPubkey: String?,
    followedPubkeys: Set<String>,
    score: Double?
): Boolean = when (setting) {
    ChatImages.ALL -> true
    ChatImages.OFF -> false
    ChatImages.TRUSTED ->
        authorPubkey == viewerPubkey ||
            authorPubkey == hostPubkey ||
            authorPubkey in followedPubkeys ||
            (score != null && score >= 0.4)
}
