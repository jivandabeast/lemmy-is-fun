package dev.lif.lemmy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PostFormTest {
    private val good = PostForm(community = "linux", title = "Hello")

    @Test fun `completes links and refuses what can't be one`() {
        assertEquals("https://example.com/a", completeLink(" example.com/a "))
        assertEquals("http://localhost:8536/x.png", completeLink("http://localhost:8536/x.png"))
        listOf("", "word", "two words.com", "ftp://example.com").forEach { assertNull(it, completeLink(it)) }
    }

    @Test fun `tidies what was typed`() = assertEquals(
        PostForm("linux@lemmy.ml", "Hello", "https://example.com", "text"),
        PostForm(" !linux@lemmy.ml", " Hello ", "example.com", "text\n").cleaned(),
    )

    @Test fun `names the first thing to fix`() {
        assertNull(good.problem())
        assertNull(good.copy(url = "https://example.com").problem())
        assertEquals(PostField.Title, PostForm(title = "ab").problem()?.first)
        assertEquals(PostField.Title, good.copy(title = "x".repeat(201)).problem()?.first)
        assertEquals(PostField.Link, good.copy(url = "nonsense", community = "").problem()?.first)
        assertEquals(PostField.Community, good.copy(community = "").problem()?.first)
    }

    @Test fun `crossposts name the original and quote its text`() {
        val post = Post(id = 1, name = "Title", url = "https://example.com", body = "one\n\ntwo\n", nsfw = true, apId = "https://a.example/post/1")
        assertEquals(
            PostForm("", "Title", "https://example.com", "cross-posted from: https://a.example/post/1\n\n> one\n>\n> two", nsfw = true),
            crosspost(post),
        )
        assertEquals("cross-posted from: https://a.example/post/1", crosspost(post.copy(body = null)).text)
    }

    @Test fun `tells which field the server complains about`() {
        fun field(code: String?) = LemmyException("x", code = code).field
        assertEquals(PostField.Title, field("invalid_post_title"))
        assertEquals(PostField.Link, field("invalid_url"))
        assertEquals(PostField.Community, field("only_mods_can_post_in_community"))
        assertNull(field("rate_limit_error"))
        assertNull(field(null))
    }
}
