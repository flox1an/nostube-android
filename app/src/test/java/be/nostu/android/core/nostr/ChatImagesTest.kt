package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatImagesTest {
    @Test
    fun findsPictureLinksOnly() {
        val text = "lol https://a.example/x.GIF, (https://b.example/y.png?w=2) " +
            "https://c.example/page https://d.example/v.mp4 ftp://e.example/z.jpg"
        assertEquals(
            listOf("https://a.example/x.GIF", "https://b.example/y.png?w=2"),
            chatImageLinks(text)
        )
        assertEquals(
            listOf("https://b.example/y.png?w=2"),
            chatImageLinks("https://b.example/y.png?w=2 and https://b.example/y.png?w=2")
        )
        val many = "https://h.example/1.jpg https://h.example/2.jpg " +
            "https://h.example/3.jpg https://h.example/4.jpg"
        assertEquals(3, chatImageLinks(many).size)
    }

    @Test
    fun stripsShownLinksFromTextCleanly() {
        val text = "look https://a.example/x.gif!"
        val links = chatImageLinks(text)
        assertEquals("look !", withoutChatImageLinks(text, links))
        assertEquals("", withoutChatImageLinks("https://a.example/x.gif", listOf("https://a.example/x.gif")))
        assertEquals(
            "before after",
            withoutChatImageLinks(
                "before https://a.example/x.png after",
                listOf("https://a.example/x.png")
            )
        )
        // Does not corrupt another URL that merely starts with the stripped link
        assertEquals(
            "see https://a.example/x.png/details",
            withoutChatImageLinks(
                "see https://a.example/x.png https://a.example/x.png/details",
                listOf("https://a.example/x.png")
            )
        )
        assertEquals(
            "line one\nline two",
            withoutChatImageLinks(
                "line one\nhttps://a.example/x.webp\nline two",
                listOf("https://a.example/x.webp")
            )
        )
    }

    @Test
    fun trustedAuthorsShowPicturesAtOnce() {
        val followed = setOf("friend")
        val trusted: (String, Double?) -> Boolean = { author, score ->
            isTrustedChatAuthor(ChatImages.TRUSTED, author, "me", "host", followed, score)
        }
        assertTrue(trusted("me", null))
        assertTrue(trusted("host", null))
        assertTrue(trusted("friend", null))
        assertTrue(trusted("other", 0.9))
        assertTrue(trusted("other", 0.4))
        assertFalse(trusted("other", 0.39))
        assertFalse(trusted("other", null))
        assertTrue(isTrustedChatAuthor(ChatImages.ALL, "other", "me", "host", followed, null))
        assertFalse(isTrustedChatAuthor(ChatImages.OFF, "me", "me", "host", followed, 1.0))
    }
}
