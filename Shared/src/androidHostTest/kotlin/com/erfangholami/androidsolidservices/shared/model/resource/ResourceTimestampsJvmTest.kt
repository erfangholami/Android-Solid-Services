package com.erfangholami.androidsolidservices.shared.model.resource

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.random.Random

class ResourceTimestampsJvmTest {

    @Test
    fun `the parsers read what java time writes`() {
        val random = Random(1)
        repeat(5_000) {
            val instant = Instant.ofEpochMilli(random.nextLong(0, 4_000_000_000_000L))
            val time = OffsetDateTime.ofInstant(instant, ZoneOffset.ofTotalSeconds(random.nextInt(-72, 73) * 900))

            assertEquals(instant.toEpochMilli(), parseIsoInstantMillis(instant.toString()))
            assertEquals(instant.toEpochMilli(), parseIsoInstantMillis(time.toString()))
            assertEquals(instant.epochSecond * 1000, parseHttpDateMillis(DateTimeFormatter.RFC_1123_DATE_TIME.format(time)))
        }
    }
}
