package be.nostu.android.core.nostr

import java.net.URI

sealed interface DeepLinkTarget {
    data class Profile(val pubkeyHex: String) : DeepLinkTarget
    data class Content(val entity: NostrEntity) : DeepLinkTarget
}

/**
 * Parses incoming Android Intent URIs (`nostr:...` or `https://nostu.be/...`)
 * into a concrete in-app navigation target.
 */
object DeepLinkParser {
    private val NOSTR_BECH32 = Regex("(npub1|nprofile1|nevent1|naddr1|note1)[a-z0-9]+", RegexOption.IGNORE_CASE)

    fun parse(rawUri: String?): DeepLinkTarget? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase()
        val candidate = when {
            lower.startsWith("nostr:") -> trimmed.substringAfter(":").trimStart('/')
            lower.startsWith("https://") || lower.startsWith("http://") -> {
                val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
                val host = uri.host?.lowercase() ?: return null
                if (host != "nostu.be" && host != "www.nostu.be") return null
                NOSTR_BECH32.find(uri.path.orEmpty())?.value ?: return null
            }
            else -> return null
        }

        val entity = Nip19.decodeEntity(candidate) ?: return null
        return when (entity) {
            is NostrEntity.Profile -> DeepLinkTarget.Profile(entity.pubkey)
            is NostrEntity.Event, is NostrEntity.Address -> DeepLinkTarget.Content(entity)
        }
    }
}
