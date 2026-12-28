package com.erfangholami.androidsolidservices.shared.model.resource

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResourceTimestampsTest {

    private val expected = 1_751_371_509_000L

    @Test
    fun `an HTTP date becomes epoch milliseconds`() {
        listOf(
            "Tue, 01 Jul 2025 12:05:09 GMT",
            "Tue, 1 Jul 2025 12:05:09 GMT",
            "tue, 01 jul 2025 12:05:09 gmt",
            "01 Jul 2025 12:05:09 GMT",
            "Tue, 01 Jul 2025 14:05:09 +0200",
        ).forEach { assertEquals(expected, parseHttpDateMillis(it), it) }
        assertEquals(expected - 9_000, parseHttpDateMillis("Tue, 01 Jul 2025 12:05 GMT"))
    }

    @Test
    fun `an ISO time becomes epoch milliseconds`() {
        listOf("2025-07-01T12:05:09Z", "2025-07-01T14:05:09+02:00", "2025-07-01T12:05:09.000Z")
            .forEach { assertEquals(expected, parseIsoInstantMillis(it), it) }
        assertEquals(expected - 9_000, parseIsoInstantMillis("2025-07-01T12:05Z"))
        assertEquals(expected - 9_000, parseIsoInstantMillis("2025-07-01T14:05+02:00"))
        assertEquals(expected + 123, parseIsoInstantMillis("2025-07-01T12:05:09.123456Z"))
    }

    @Test
    fun `a text that is not a time has no value`() {
        listOf(null, "", " ", "yesterday", "Tue, 31 Feb 2025 00:00:00 GMT", "Tue, 01 Xxx 2025 00:00:00 GMT", "2025-07-01")
            .forEach { assertNull(parseHttpDateMillis(it), it) }
        listOf(null, "", " ", "yesterday", "2025-02-30T00:00:00Z", "2025-07-01T12:05:09", "2025-07-01")
            .forEach { assertNull(parseIsoInstantMillis(it), it) }
    }

    @Test
    fun `a stat time is in seconds`() {
        assertEquals(expected, statSecondsToMillis(1_751_371_509))
        assertNull(statSecondsToMillis(null))
    }
}
