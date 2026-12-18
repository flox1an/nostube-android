package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSafetyTest {
    private val sha = "a".repeat(64)

    @Test
    fun `effective nsfw filter only relaxes hide after age confirmation`() {
        assertEquals(NsfwFilterMode.HIDE, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.HIDE, ageConfirmed = true))
        assertEquals(NsfwFilterMode.SHOW, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.SHOW, ageConfirmed = true))
        assertEquals(NsfwFilterMode.WARNING, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.WARNING, ageConfirmed = true))
        assertEquals(NsfwFilterMode.HIDE, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.SHOW, ageConfirmed = false))
        assertEquals(NsfwFilterMode.HIDE, ContentSafety.effectiveNsfwFilter(NsfwFilterMode.WARNING, ageConfirmed = false))
    }

    @Test
    fun `nsfw tags and platform attributes normalize case and prefixes`() {
        assertTrue(ContentSafety.isNsfwTag(" #NSFW "))
        assertTrue(ContentSafety.isNsfwTag("porn"))
        assertTrue(ContentSafety.isNsfwTag("XXX"))
        assertTrue(ContentSafety.isNsfwTag("hentai"))
        assertFalse(ContentSafety.isNsfwTag("bitcoin"))

        assertFalse(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("t"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("d", "xhamster-123"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("d", "porntubeai-1"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("d", "pmvhaven-1"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("source", "XHAMSTER"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("client", "porntubeai"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("client", "pmvhaven"))))
        assertTrue(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("t", "NSFW"))))
        assertFalse(ContentSafety.hasNsfwPlatformAttributes(listOf(listOf("source", "other"), listOf("client", "nostube"))))
    }

    @Test
    fun `youtube detection and non-blossom server checks are case-insensitive`() {
        assertTrue(ContentSafety.isYouTubeUrl("https://www.youtube.com/watch?v=abc"))
        assertTrue(ContentSafety.isYouTubeUrl("https://youtube.com/shorts/abc"))
        assertTrue(ContentSafety.isYouTubeUrl("https://youtube.com/embed/abc"))
        assertTrue(ContentSafety.isYouTubeUrl("https://youtu.be/abc"))
        assertFalse(ContentSafety.isYouTubeUrl("https://example.com/youtube.com/watch"))

        assertTrue(ContentSafety.isNonBlossomServer("https://video.nostr.build/$sha.mp4"))
        assertTrue(ContentSafety.isNonBlossomServer("https://cdn.nostrcheck.me/$sha.mp4"))
        assertFalse(ContentSafety.isNonBlossomServer("https://blossom.primal.net/$sha.mp4"))
        assertFalse(ContentSafety.isNonBlossomServer("not a url"))
    }

    @Test
    fun `extractBlossomHash accepts only root hash paths`() {
        assertEquals(sha to "mp4", ContentSafety.extractBlossomHash("https://blossom.primal.net/$sha.mp4"))
        assertEquals(sha to null, ContentSafety.extractBlossomHash("https://blossom.primal.net/$sha"))
        assertEquals(sha to "MP4", ContentSafety.extractBlossomHash("https://blossom.primal.net/${sha.uppercase()}.MP4"))

        assertNull(ContentSafety.extractBlossomHash("data:video/mp4;base64,AAAA"))
        assertNull(ContentSafety.extractBlossomHash("https://video.nostr.build/$sha.mp4"))
        assertNull(ContentSafety.extractBlossomHash("https://blossom.primal.net/sub/$sha.mp4"))
        assertNull(ContentSafety.extractBlossomHash("https://blossom.primal.net/not-a-hash"))
        assertNull(ContentSafety.extractBlossomHash("://invalid"))
    }

    @Test
    fun `event media urls reject unsafe schemes and private network targets`() {
        assertTrue(ContentSafety.isAllowedEventMediaUrl("https://example.com/video.mp4"))
        assertTrue(ContentSafety.isAllowedEventMediaUrl("http://example.com/video.mp4"))
        assertTrue(ContentSafety.isAllowedEventMediaUrl("https://8.8.8.8/video.mp4"))
        assertTrue(ContentSafety.isAllowedEventMediaUrl("http://172.32.0.1/video.mp4"))
        assertTrue(ContentSafety.isAllowedEventMediaUrl("http://100.128.0.1/video.mp4"))
        assertTrue(ContentSafety.isAllowedEventMediaUrl("http://[::ffff:8.8.8.8]/video.mp4"))

        assertFalse(ContentSafety.isAllowedEventMediaUrl("ftp://example.com/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("javascript:alert(1)"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("https://user:pass@example.com/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("https:///missing-host.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://localhost/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://foo.localhost/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://127.0.0.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://10.0.0.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://192.168.1.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://172.16.0.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://172.31.255.255/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://169.254.1.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://100.64.0.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://100.127.255.255/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://224.0.0.1/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://0.0.0.0/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[::1]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[::]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[fc00::1]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[fd12::1]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[fe80::1]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[feb0::1]/video.mp4"))
        assertFalse(ContentSafety.isAllowedEventMediaUrl("http://[::ffff:127.0.0.1]/video.mp4"))
    }
}
