package dev.lif.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PlainTextTest {
    @Test fun `drops formatting but keeps the words`() =
        assertEquals("Some bold text", plainText("Some **bold** text\n"))

    @Test fun `runs paragraphs on without blank lines`() =
        assertEquals("One\nTwo", plainText("One\n\n\nTwo"))

    @Test fun `keeps link words and leaves out addresses and pictures`() =
        assertEquals("See this page now", plainText("See [this **page**](https://a.example) now ![cat](https://b.example/c.png)"))
}
