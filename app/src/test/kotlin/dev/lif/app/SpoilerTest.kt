package dev.lif.app

import dev.lif.app.MarkdownPart.Body
import dev.lif.app.MarkdownPart.Spoiler
import org.junit.Assert.assertEquals
import org.junit.Test

class SpoilerTest {
    @Test fun `splits spoilers from the text around them`() {
        assertEquals(
            listOf(Body("before"), Spoiler("The end", "he **dies**\nreally"), Body("after")),
            splitSpoilers("before\n::: spoiler The end\nhe **dies**\nreally\n:::\nafter"),
        )
    }

    @Test fun `copes with missing titles and endings`() {
        assertEquals(listOf(Spoiler("spoiler", "text")), splitSpoilers(":::spoiler\ntext"))
        assertEquals(listOf(Body("plain ::: text")), splitSpoilers("plain ::: text"))
        assertEquals(emptyList<MarkdownPart>(), splitSpoilers(""))
    }
}
