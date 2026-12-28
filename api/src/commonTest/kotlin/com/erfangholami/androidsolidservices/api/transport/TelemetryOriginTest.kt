package com.erfangholami.androidsolidservices.api.transport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TelemetryOriginTest {

    @Test
    fun `the container path is dropped`() {
        assertEquals(
            "https://alice.pod.example",
            telemetryOrigin("https://alice.pod.example/private/health/notes.ttl"),
        )
    }

    @Test
    fun `the query is dropped`() {
        assertEquals(
            "https://pod.example",
            telemetryOrigin("https://pod.example/inbox/?since=2026-01-01&token=secret"),
        )
    }

    @Test
    fun `the fragment is dropped`() {
        assertEquals(
            "https://pod.example",
            telemetryOrigin("https://pod.example/profile/card#me"),
        )
    }

    @Test
    fun `userinfo never survives`() {
        val origin = telemetryOrigin("https://alice:secret@pod.example/private/x")
        assertEquals("https://pod.example", origin)
        assertFalse(origin.contains("alice"))
        assertFalse(origin.contains("secret"))
    }

    @Test
    fun `a non-default port is kept so providers stay distinguishable`() {
        assertEquals(
            "https://pod.example:8443",
            telemetryOrigin("https://pod.example:8443/storage/x.ttl"),
        )
    }

    @Test
    fun `scheme and host are lowercased so one provider is one bucket`() {
        assertEquals(
            "https://pod.example",
            telemetryOrigin("HTTPS://POD.EXAMPLE/Storage/X.ttl"),
        )
    }

    @Test
    fun `a hostless uri degrades to unknown rather than leaking the rest`() {
        val origin = telemetryOrigin("mailto:alice@pod.example")
        assertEquals("mailto://unknown", origin)
        assertFalse(origin.contains("alice"))
    }

    @Test
    fun `no path segment of a deep pod uri appears anywhere in the output`() {
        val origin = telemetryOrigin("https://pod.example/private/2026/health/cardiology/report.ttl")
        listOf("private", "2026", "health", "cardiology", "report").forEach {
            assertFalse(origin.contains(it), "segment '$it' leaked into '$origin'")
        }
    }
}
