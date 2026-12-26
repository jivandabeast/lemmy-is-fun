package dev.lif.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FormatTest {
    private val now = Instant.parse("2026-12-25T12:00:00Z")

    @Test fun `ages with and without a time zone`() {
        assertEquals("now", shortAge("2026-12-25T11:59:40.123456Z", now))
        assertEquals("3h", shortAge("2026-12-25T09:00:00", now))
        assertEquals("2y", shortAge("2024-12-01T00:00:00Z", now))
        assertEquals("", shortAge("nonsense", now))
    }

    @Test fun `counts stay short`() {
        assertEquals("9999", shortCount(9999))
        assertEquals("12k", shortCount(12_345))
        assertEquals("-12k", shortCount(-12_345))
        assertEquals("1.2M", shortCount(1_250_000))
        assertEquals("1 comment", plural(1, "comment"))
    }
}
