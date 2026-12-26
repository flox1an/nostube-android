package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteListTest {
    private val publicMutedPk = "a".repeat(64)
    private val privateMutedPk = "b".repeat(64)
    private val allowedPk = "c".repeat(64)
    private val botPublisher = "0".repeat(64)

    private fun video(
        id: String = "v1",
        pubkey: String = allowedPk,
        title: String = "Normal video",
        description: String = "",
        hashtags: List<String> = emptyList(),
        liveHostPubkey: String? = null
    ) = VideoItem(
        id = id,
        kind = if (liveHostPubkey != null) NostrKinds.LIVE_EVENT else NostrKinds.VIDEO_VERTICAL,
        dTag = id,
        pubkey = pubkey,
        title = title,
        description = description,
        thumbnailUrl = null,
        blurhash = null,
        durationSeconds = 30L,
        publishedAt = 1_700_000_000L,
        createdAt = 1_700_000_000L,
        hashtags = hashtags,
        variants = listOf(VideoVariant("https://cdn.example/$id.mp4")),
        subtitles = emptyList(),
        chapters = emptyList(),
        contentWarning = null,
        isShort = liveHostPubkey == null,
        relayUrl = null,
        liveStreamAddress = liveHostPubkey?.let { "30311:$pubkey:$id" },
        liveHostPubkey = liveHostPubkey
    )

    @Test
    fun mergesPublicAndEncryptedPrivateNip44MuteListsWithoutLeakingPrivateTags() {
        val (privHex, pubHex) = NostrCrypto.generateKeyPair()
        val publicTags = listOf(
            listOf("p", publicMutedPk.uppercase()),
            listOf("t", "#SpamTag")
        )
        val privateTags = listOf(
            listOf("p", privateMutedPk),
            listOf("e", "deadbeef"),
            listOf("word", "scamcoin")
        )
        val convKey = Nip44.conversationKey(privHex, pubHex)
        val ciphertext = Nip44.encrypt(MuteListParser.serializePrivateTags(privateTags), convKey)
        val decrypted = Nip44.decrypt(ciphertext, convKey)

        val base = MuteListParser.fromPublicTags(publicTags)
        val merged = MuteListParser.withDecryptedPrivateContent(base, decrypted)

        // Public and private sets remain cleanly separated
        assertEquals(setOf(publicMutedPk), merged.publicPubkeys)
        assertEquals(setOf(privateMutedPk), merged.privatePubkeys)
        assertEquals(setOf(publicMutedPk, privateMutedPk), merged.allPubkeys)

        // Filters Shorts/Videos by public pubkey, private pubkey, live host pubkey, event ID, hashtag, and word
        assertTrue(merged.isVideoMuted(video(pubkey = publicMutedPk)))
        assertTrue(merged.isVideoMuted(video(pubkey = privateMutedPk)))
        assertTrue(merged.isVideoMuted(video(pubkey = botPublisher, liveHostPubkey = privateMutedPk)))
        assertTrue(merged.isVideoMuted(video(id = "DEADBEEF")))
        assertTrue(merged.isVideoMuted(video(hashtags = listOf("spamtag"))))
        assertTrue(merged.isVideoMuted(video(title = "Buy SCAMCOIN now")))
        assertFalse(merged.isVideoMuted(video(pubkey = allowedPk, title = "Bitcoin tutorial")))

        // Filters comments and live chat messages too
        assertTrue(merged.isCommentMuted(VideoComment("c1", privateMutedPk, "hi", 1L)))
        assertTrue(merged.isCommentMuted(VideoComment("c2", allowedPk, "check out scamcoin", 1L)))
        assertFalse(merged.isCommentMuted(VideoComment("c3", allowedPk, "nice video!", 1L)))

        assertTrue(merged.isLiveChatMessageMuted(LiveChatMessage("m1", privateMutedPk, "hi", 1L)))
        assertTrue(merged.isLiveChatMessageMuted(LiveChatMessage("m2", allowedPk, "scamcoin", 1L)))
        assertFalse(merged.isLiveChatMessageMuted(LiveChatMessage("m3", allowedPk, "gm!", 1L)))
    }

    @Test
    fun decryptsLegacyNip04PrivateMuteList() {
        val (privHex, pubHex) = NostrCrypto.generateKeyPair()
        val privateTags = listOf(listOf("p", privateMutedPk))
        val ciphertext = Nip44.encryptNip04(MuteListParser.serializePrivateTags(privateTags), privHex, pubHex)
        assertTrue(ciphertext.contains("?iv="))
        val decrypted = Nip44.decryptNip04(ciphertext, privHex, pubHex)

        val merged = MuteListParser.withDecryptedPrivateContent(MuteListSnapshot.EMPTY, decrypted)
        assertTrue(merged.isAuthorMuted(privateMutedPk))
        assertFalse(merged.isAuthorMuted(allowedPk))
    }
}
