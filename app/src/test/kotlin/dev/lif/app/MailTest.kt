package dev.lif.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MailTest {
    @Test fun `mail is new only when written after the newest known`() {
        assertTrue(isNew("2027-01-01T10:00:00.5Z", null))
        assertTrue(isNew("2027-01-01T10:00:01.123456Z", "2027-01-01T10:00:00.999999Z"))
        assertFalse(isNew("2027-01-01T10:00:00.5Z", "2027-01-01T10:00:00.5Z"))
        assertFalse(isNew("2026-12-31T23:59:59Z", "2027-01-01T10:00:00.5Z"))
    }
}
