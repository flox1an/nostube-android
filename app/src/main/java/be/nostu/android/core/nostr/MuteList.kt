package be.nostu.android.core.nostr

import androidx.compose.runtime.Immutable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Combined NIP-51 (kind 10000) mute list state for the signed-in user, keeping
 * public tags and decrypted private tags separated so republishing never leaks
 * private entries into public tags.
 */
@Immutable
data class MuteListSnapshot(
    val publicPubkeys: Set<String> = emptySet(),
    val privatePubkeys: Set<String> = emptySet(),
    val publicEventIds: Set<String> = emptySet(),
    val privateEventIds: Set<String> = emptySet(),
    val publicHashtags: Set<String> = emptySet(),
    val privateHashtags: Set<String> = emptySet(),
    val publicWords: Set<String> = emptySet(),
    val privateWords: Set<String> = emptySet(),
    val privateTags: List<List<String>> = emptyList()
) {
    val allPubkeys: Set<String> = publicPubkeys + privatePubkeys
    val allEventIds: Set<String> = publicEventIds + privateEventIds
    val allHashtags: Set<String> = publicHashtags + privateHashtags
    val allWords: Set<String> = publicWords + privateWords

    val isEmpty: Boolean
        get() = allPubkeys.isEmpty() && allEventIds.isEmpty() && allHashtags.isEmpty() && allWords.isEmpty()

    fun isAuthorMuted(pubkey: String): Boolean {
        val clean = pubkey.trim().lowercase()
        return clean.isNotEmpty() && clean in allPubkeys
    }

    fun isVideoMuted(video: VideoItem): Boolean {
        if (isEmpty) return false
        if (video.pubkey.lowercase() in allPubkeys) return true
        if (video.creatorPubkey.lowercase() in allPubkeys) return true
        if (video.id.lowercase() in allEventIds) return true
        if (allHashtags.isNotEmpty()) {
            for (raw in video.hashtags) {
                val tag = normalizeTag(raw)
                if (tag.isNotEmpty() && tag in allHashtags) return true
            }
        }
        if (allWords.isNotEmpty()) {
            if (containsMutedWord(video.title) || containsMutedWord(video.description)) return true
        }
        return false
    }

    fun isCommentMuted(comment: VideoComment): Boolean {
        if (isEmpty) return false
        if (comment.pubkey.lowercase() in allPubkeys) return true
        if (comment.id.lowercase() in allEventIds) return true
        if (allWords.isNotEmpty() && containsMutedWord(comment.content)) return true
        return false
    }

    fun isLiveChatMessageMuted(message: LiveChatMessage): Boolean {
        if (isEmpty) return false
        if (message.pubkey.lowercase() in allPubkeys) return true
        if (message.id.lowercase() in allEventIds) return true
        if (allWords.isNotEmpty() && containsMutedWord(message.content)) return true
        return false
    }

    private fun containsMutedWord(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return allWords.any { word -> lower.contains(word) }
    }

    companion object {
        val EMPTY = MuteListSnapshot()

        internal fun normalizeHex(raw: String): String = raw.trim().lowercase()
        internal fun normalizeTag(raw: String): String = raw.trim().lowercase().removePrefix("#")
        internal fun normalizeWord(raw: String): String = raw.trim().lowercase()
    }
}

object MuteListParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun fromPublicTags(tags: List<List<String>>): MuteListSnapshot {
        val pks = LinkedHashSet<String>()
        val ids = LinkedHashSet<String>()
        val hashtags = LinkedHashSet<String>()
        val words = LinkedHashSet<String>()
        collectTags(tags, pks, ids, hashtags, words)
        return MuteListSnapshot(
            publicPubkeys = pks,
            publicEventIds = ids,
            publicHashtags = hashtags,
            publicWords = words
        )
    }

    fun parsePrivateTags(plaintext: String): List<List<String>>? =
        runCatching { json.decodeFromString<List<List<String>>>(plaintext.trim()) }.getOrNull()

    fun withPrivateTags(base: MuteListSnapshot, privateTags: List<List<String>>): MuteListSnapshot {
        val pks = LinkedHashSet<String>()
        val ids = LinkedHashSet<String>()
        val hashtags = LinkedHashSet<String>()
        val words = LinkedHashSet<String>()
        collectTags(privateTags, pks, ids, hashtags, words)
        return base.copy(
            privatePubkeys = pks,
            privateEventIds = ids,
            privateHashtags = hashtags,
            privateWords = words,
            privateTags = privateTags
        )
    }

    fun withDecryptedPrivateContent(base: MuteListSnapshot, plaintext: String): MuteListSnapshot {
        val tags = parsePrivateTags(plaintext) ?: return base
        return withPrivateTags(base, tags)
    }

    fun serializePrivateTags(tags: List<List<String>>): String =
        json.encodeToString(tags)

    private fun collectTags(
        tags: List<List<String>>,
        pubkeys: MutableSet<String>,
        eventIds: MutableSet<String>,
        hashtags: MutableSet<String>,
        words: MutableSet<String>
    ) {
        for (tag in tags) {
            if (tag.size < 2) continue
            val value = tag[1]
            when (tag[0]) {
                "p" -> MuteListSnapshot.normalizeHex(value).takeIf { it.isNotEmpty() }?.let(pubkeys::add)
                "e" -> MuteListSnapshot.normalizeHex(value).takeIf { it.isNotEmpty() }?.let(eventIds::add)
                "t" -> MuteListSnapshot.normalizeTag(value).takeIf { it.isNotEmpty() }?.let(hashtags::add)
                "word" -> MuteListSnapshot.normalizeWord(value).takeIf { it.isNotEmpty() }?.let(words::add)
            }
        }
    }
}
