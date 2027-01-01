package dev.lif.lemmy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    private fun post(title: String = "Some news", url: String? = null, community: String = "linux", host: String = "lemmy.ml") = PostView(
        Post(id = 1, name = title, url = url), Person(id = 1, name = "ann"),
        Community(id = 1, name = community, actorId = "https://$host/c/$community", local = false),
    )

    private fun PostFilter.hides(view: PostView) = cleaned().hides(view, inCommunity = false)

    @Test fun `finds text anywhere in a title`() {
        val filter = PostFilter(FilterKind.Title, " ELECTION ")
        assertTrue(filter.hides(post("The elections are over")))
        assertFalse(filter.hides(post("The vote is over")))
        assertFalse("an empty filter hides nothing", PostFilter(FilterKind.Title, " ").hides(post()))
    }

    @Test fun `matches a site with its subdomains only`() {
        val filter = PostFilter(FilterKind.Site, "https://www.Example.com/page")
        assertTrue(filter.hides(post(url = "https://example.com/x")))
        assertTrue(filter.hides(post(url = "https://www.example.com/x")))
        assertTrue(filter.hides(post(url = "https://news.example.com/x")))
        assertFalse(filter.hides(post(url = "https://notexample.com/x")))
        assertFalse(filter.hides(post(url = null)))
    }

    @Test fun `matches communities by full name or on every server`() {
        assertTrue(PostFilter(FilterKind.Community, "!linux@lemmy.ml").hides(post()))
        assertFalse(PostFilter(FilterKind.Community, "linux@lemmy.world").hides(post()))
        assertTrue(PostFilter(FilterKind.Community, "Linux").hides(post()))
        assertFalse("when opened on purpose", PostFilter(FilterKind.Community, "linux").hides(post(), inCommunity = true))
    }

    @Test fun `can be limited to one community`() {
        val filter = PostFilter(FilterKind.Title, "news", community = "linux@lemmy.ml")
        assertTrue(filter.hides(post()))
        assertTrue("also when it is open", filter.hides(post(), inCommunity = true))
        assertFalse(filter.hides(post(community = "world")))
    }

    @Test fun `turns what other apps share into a post`() {
        assertEquals(PostForm(title = "A page", url = "https://a.example/x?y=1"), sharedPost("https://a.example/x?y=1", "A page"))
        assertEquals(PostForm(title = "Look at this:", url = "https://a.example"), sharedPost("Look at this: https://a.example", null))
        assertEquals(PostForm(title = "Note", text = "two\nlines"), sharedPost("two\nlines", "Note"))
        assertEquals(PostForm(text = "Just words"), sharedPost("Just words", null))
        val long = "x".repeat(300)
        assertEquals(PostForm(url = "https://a.example", text = long), sharedPost("$long\nhttps://a.example", null))
        assertEquals("the link isn't repeated", PostForm(title = "T", url = "https://a.example"), sharedPost("T\nhttps://a.example", "T"))
    }
}
