package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImgproxyUrlBuilderTest {
    private val sha = "a".repeat(64)
    private val author = "ABCDEF".repeat(10) + "ABCD"

    @Test
    fun `preset thumbnail urls normalize base hints extension and author`() {
        assertEquals(
            "https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha",
            ImgproxyUrlBuilder.presetThumbnailUrl(ImgproxyUrlBuilder.Preset.FEED_PREVIEW, sha),
        )
        assertEquals(
            "https://imgproxy.nostu.be/v1/preset/embed-card-v1/$sha.jpg",
            ImgproxyUrlBuilder.presetThumbnailUrl(ImgproxyUrlBuilder.Preset.EMBED_CARD, sha, "jpg", baseUrl = "   "),
        )

        val custom = ImgproxyUrlBuilder.presetThumbnailUrl(
            preset = ImgproxyUrlBuilder.Preset.PROFILE_AVATAR,
            sha256 = sha,
            extension = "png",
            serverHints = listOf(
                "https://Blossom.Primal.net/path",
                "blossom.primal.net",
                "localhost",
                "https://cdn.satellite.earth/",
                "https://b.example",
                "https://c.example",
                "https://d.example",
            ),
            authorPubkey = author,
            baseUrl = " https://img.example.com/ ",
        )
        assertEquals(
            "https://img.example.com/v1/preset/profile-avatar-v1/$sha.png" +
                "?xs=blossom.primal.net&xs=cdn.satellite.earth&xs=b.example&xs=c.example&as=${author.lowercase()}",
            custom,
        )
    }

    @Test
    fun `resolve video thumbnail keeps non-blossom urls and builds blossom presets`() {
        assertEquals(
            "https://example.com/thumb.jpg",
            ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
                rawThumbnailUrl = "https://example.com/thumb.jpg",
                primaryVideoUrl = null,
                primaryVideoSha256 = null,
                authorPubkey = author,
            ),
        )

        val noExtension = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = "https://blossom.primal.net/$sha",
            primaryVideoUrl = null,
            primaryVideoSha256 = null,
            authorPubkey = "B".repeat(64),
            blossomFallbackServers = listOf("https://cdn.satellite.earth"),
        )!!
        assertEquals(
            "https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha?xs=blossom.primal.net&xs=cdn.satellite.earth&as=${"b".repeat(64)}",
            noExtension,
        )

        val fromVideo = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = "  ",
            primaryVideoUrl = "https://blossom.primal.net/$sha.mp4",
            primaryVideoSha256 = null,
            authorPubkey = author,
            blossomFallbackServers = listOf("https://cdn.satellite.earth"),
        )!!
        assertTrue(fromVideo.startsWith("https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha.mp4?"))
        assertTrue(fromVideo.contains("xs=blossom.primal.net"))
        assertTrue(fromVideo.contains("xs=cdn.satellite.earth"))

        val fromHls = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = null,
            primaryVideoUrl = "https://blossom.primal.net/$sha.m3u8",
            primaryVideoSha256 = null,
            authorPubkey = author,
        )!!
        assertEquals(
            "https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha.mp4?xs=blossom.primal.net&as=${author.lowercase()}",
            fromHls,
        )

        val fromHash = ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
            rawThumbnailUrl = null,
            primaryVideoUrl = null,
            primaryVideoSha256 = sha,
            authorPubkey = author,
        )!!
        assertEquals("https://imgproxy.nostu.be/v1/preset/feed-preview-v1/$sha.mp4?as=${author.lowercase()}", fromHash)

        assertNull(
            ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
                rawThumbnailUrl = null,
                primaryVideoUrl = null,
                primaryVideoSha256 = "too-short",
                authorPubkey = author,
            ),
        )
        assertNull(
            ImgproxyUrlBuilder.resolveVideoThumbnailUrl(
                rawThumbnailUrl = null,
                primaryVideoUrl = null,
                primaryVideoSha256 = null,
                authorPubkey = author,
            ),
        )
    }

    @Test
    fun `avatar resolution routes blossom urls through profile preset`() {
        assertNull(ImgproxyUrlBuilder.resolveAvatarUrl(null, author))
        assertNull(ImgproxyUrlBuilder.resolveAvatarUrl("  ", author))
        assertEquals(
            "https://example.com/avatar.png",
            ImgproxyUrlBuilder.resolveAvatarUrl("https://example.com/avatar.png", author),
        )
        assertEquals(
            "https://imgproxy.nostu.be/v1/preset/profile-avatar-v1/$sha.jpg?xs=blossom.primal.net&as=${author.lowercase()}",
            ImgproxyUrlBuilder.resolveAvatarUrl("https://blossom.primal.net/$sha.jpg", author),
        )
    }
}
