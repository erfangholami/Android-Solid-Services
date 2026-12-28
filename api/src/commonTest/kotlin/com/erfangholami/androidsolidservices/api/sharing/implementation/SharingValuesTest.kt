package com.erfangholami.androidsolidservices.api.sharing.implementation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class SharingValuesTest {

    private fun assertInstant(expected: String, text: String) =
        assertEquals(Instant.parse(expected), parseNotificationInstant(text), text)

    @Test
    fun `a date and time is read with its time zone`() {
        assertInstant("2026-03-01T10:20:30Z", "2026-03-01T10:20:30Z")
        assertInstant("2026-03-01T08:20:30Z", "2026-03-01T10:20:30+02:00")
        assertInstant("2026-03-01T10:20:30.123456789Z", "2026-03-01T10:20:30.123456789Z")
        assertInstant("2026-03-01T10:20:30Z", "2026-03-01t10:20:30z")
    }

    @Test
    fun `a text without a time zone is in UTC`() {
        assertInstant("2026-03-01T10:20:30Z", "2026-03-01T10:20:30")
        assertInstant("2026-03-01T10:20:00Z", "2026-03-01T10:20")
        assertInstant("2026-03-01T00:00:00Z", "2026-03-01")
    }

    @Test
    fun `a text that is not a date is before all others`() {
        listOf(null, "", "yesterday", "2026-13-41", "2026-03-01T99:00:00Z", "2026-03-01 10:20:30", "1767225600").forEach {
            assertEquals(Instant.DISTANT_PAST, parseNotificationInstant(it), it)
        }
    }

    @Test
    fun `sha1 gives the known results`() {
        fun hash(text: String) = sha1(text.encodeToByteArray()).toHexString()

        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", hash(""))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", hash("abc"))
        assertEquals("34aa973cd4c4daa4f61eeb2bdbad27316534016f", hash("a".repeat(1_000_000)))
    }
}
