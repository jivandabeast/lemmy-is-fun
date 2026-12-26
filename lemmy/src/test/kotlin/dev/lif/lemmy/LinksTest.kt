package dev.lif.lemmy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinksTest {
    private fun resolve(link: String, type: String? = null) = resolveLink(link, "home.example", type)

    @Test fun `recognises media`() {
        assertEquals(LinkTarget.Image("https://a.example/x.PNG?w=1"), resolve("https://a.example/x.PNG?w=1"))
        assertEquals(LinkTarget.Video("https://a.example/x.mp4"), resolve("https://a.example/x.mp4"))
        assertEquals(LinkTarget.Video("https://i.imgur.com/a.mp4"), resolve("https://i.imgur.com/a.gifv"))
        assertEquals(LinkTarget.Image("https://a.example/raw"), resolve("https://a.example/raw", "image/jpeg"))
    }

    @Test fun `opens communities in the app wherever they live`() {
        assertEquals(LinkTarget.CommunityPage("linux@far.example"), resolve("!linux@far.example"))
        assertEquals(LinkTarget.CommunityPage("linux@far.example"), resolve("https://far.example/c/linux"))
        assertEquals(LinkTarget.CommunityPage("linux@far.example"), resolve("/c/linux@far.example"))
        assertEquals(LinkTarget.CommunityPage("linux"), resolve("https://home.example/c/linux"))
    }

    @Test fun `opens people in the app`() {
        assertEquals(LinkTarget.PersonPage("ann@far.example"), resolve("https://far.example/u/ann"))
        assertEquals(LinkTarget.PersonPage("ann@far.example"), resolve("@ann@far.example"))
        assertEquals(LinkTarget.PersonPage("ann"), resolve("https://home.example/u/ann"))
    }

    @Test fun `leaves other sites with similar addresses alone`() {
        val url = "https://www.youtube.com/c/SomeChannel"
        assertEquals(LinkTarget.Web(url), resolve(url))
        assertEquals(LinkTarget.Web("https://old.reddit.com/u/x"), resolve("https://old.reddit.com/u/x"))
    }

    @Test fun `opens posts in the app only for this server`() {
        assertEquals(LinkTarget.PostPage(42), resolve("https://home.example/post/42"))
        assertEquals(LinkTarget.Web("https://far.example/post/42"), resolve("https://far.example/post/42"))
    }

    @Test fun `ignores links that are not web links`() {
        assertNull(resolve("javascript:alert(1)"))
        assertNull(resolve("intent://x"))
        assertNull(resolve("just text"))
    }
}
