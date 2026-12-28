package com.erfangholami.androidsolidservices.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class IriEncodingTest {

    private val samples = mapOf(
        "https://pod.example/my file.txt" to "https://pod.example/my%20file.txt",
        "https://pod.example/café/x" to "https://pod.example/caf%C3%A9/x",
        "https://pod.example/😀" to "https://pod.example/%F0%9F%98%80",
        "https://pod.example/100%" to "https://pod.example/100%25",
        "https://pod.example/%zz" to "https://pod.example/%25zz",
        "https://pod.example/a[b]|c" to "https://pod.example/a%5Bb%5D%7Cc",
        "https://pod.example/a\\b" to "https://pod.example/a%5Cb",
        "https://pod.example/x?q=a b#c d" to "https://pod.example/x?q=a%20b#c%20d",
        "  https://pod.example/x\n" to "https://pod.example/x",
    )

    private val unchanged = listOf(
        "https://pod.example/data/a%2Fb%23c/thing.ttl",
        "https://pod.example/x?q=a%2Bb#frag%2Fment",
        "https://alice.pod/profile/card#me",
        "https://pod.example/a+b;c=d,e(f)'g!~-._*$&@:",
        "http://[::1]:3000/a",
        "mailto:jane@example.com",
        "urn:uuid:123",
        "notes/a.ttl",
    )

    @Test
    fun `a character that a request line cannot have becomes an escape`() {
        samples.forEach { (iri, expected) -> assertEquals(expected, encodeIri(iri)) }
    }

    @Test
    fun `an address without such a character stays as it is`() {
        unchanged.forEach { assertEquals(it, encodeIri(it)) }
    }

    @Test
    fun `a second call changes nothing`() {
        samples.values.forEach { assertEquals(it, encodeIri(it)) }
    }

    @Test
    fun `a text that is not an address is refused and the message does not show it`() {
        listOf("my secret file.txt", "secret\\x", "https://", "mailto:my secret").forEach { text ->
            val error = assertFailsWith<IllegalArgumentException>(text) { encodeIri(text) }
            assertFalse("secret" in error.message.orEmpty())
        }
    }
}
