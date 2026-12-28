package com.erfangholami.androidsolidservices.shared.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI
import kotlin.random.Random

/** Android code gives these addresses to `java.net.URI`, thus both must accept the same texts. */
class IriSyntaxTest {

    private val samples = listOf(
        "", " ", "a", "a:b", "1a:b", "a/b:c", "?q", "#f", "//h", "//", "///x", "http:", "http://", "http:///", "http:///x", "file:/x",
        "https://h/x y", "https://h/%", "https://h/%4", "https://h/%zz", "https://h/a[b]", "https://h/?a[b]", "https://h/#a#b", "https://h/a|b",
        "https://user:pw@h:80/", "https://h:/", "https://h:abc/", "https://a_b/", "https://a@b@c/", "http://[::1]:80/", "http://[::1/", "http://[::1]x/",
        "http://[fe80::1%25en0]/", "https://é.example/", "https://h/é", "https://h/\u00a0", "https://h/\u2028", "https://h/\u0085", "https://h/😀",
        "mailto:a@b", "mailto:", "mailto:a b", "urn:a?b", "urn:?b", "urn:#b",
    )

    private val parts = listOf(
        "a", "Z", "0", "/", "//", ".", "..", "?", "#", ":", "@", "%", "%2F", "%C3%A9", " ", "é", "😀", "[", "]", "_", "-", "~", "+", "&", "=", ";", ",",
        "'", "(", ")", "!", "$", "*", "|", "\"", "<", ">", "\\", "^", "`", "{", "}", "\u00a0", "\u0001", "https:", "http://", "h.example", ":80", "mailto:",
    )

    @Test
    fun `the check accepts what java net URI accepts`() {
        val random = Random(1)
        val starts = listOf("", "https://h.example", "https://h.example/a/")
        val generated = List(20_000) { starts.random(random) + List(random.nextInt(7)) { parts.random(random) }.joinToString("") }

        (samples + generated).forEach { assertEquals(it, runCatching { URI(it) }.isSuccess, IriSyntax.isValid(it)) }
    }
}
