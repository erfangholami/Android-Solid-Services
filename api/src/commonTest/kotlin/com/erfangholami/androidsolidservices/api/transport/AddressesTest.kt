package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AddressesTest {

    private fun assertAddress(expected: String, uri: String) = assertEquals(expected, addressOf(uri).getOrNull(), uri)

    @Test
    fun `an address that is in order stays as it is`() {
        listOf(
            "https://alice.pod.example/",
            "https://alice.pod.example/profile/card#me",
            "http://localhost:3000/a/b/?c=/d/../e&f=%2E%2E",
            "https://pod.example/caf%C3%A9%2Fnotes/a;b='c'",
            "http://[::1]:3000/a",
        ).forEach { assertAddress(it, it) }
    }

    @Test
    fun `characters that a request cannot have get an escape`() {
        assertAddress("https://pod.example/my%20notes/caf%C3%A9.ttl", "https://pod.example/my notes/café.ttl")
        assertAddress("https://pod.example/my%20notes/100%25", "https://pod.example/my%20notes/100%")
    }

    @Test
    fun `one place has one address`() {
        assertAddress("https://pod.example/", "HTTPS://POD.Example")
        assertAddress("https://pod.example/?a", "https://pod.example?a")
        assertAddress("https://pod.example/Notes", "https://pod.example:443/Notes")
        assertAddress("http://pod.example/Notes", "http://pod.example:80/Notes")
        assertAddress("http://pod.example:443/Notes", "http://pod.example:443/Notes")
        assertAddress("https://pod.example/Notes", "https://pod.example:/Notes")
    }

    @Test
    fun `dot segments are resolved also when they are escaped`() {
        assertAddress("https://pod.example/b", "https://pod.example/a/../b")
        assertAddress("https://pod.example/b", "https://pod.example/a/%2e%2E/./b")
        assertAddress("https://pod.example/a/", "https://pod.example/a/b/..")
        assertAddress("https://pod.example/a/b/", "https://pod.example/a/b/.")
        assertAddress("https://pod.example/x", "https://pod.example/../../x")
        assertAddress("https://pod.example/a//b/...", "https://pod.example/a//b/...")
    }

    @Test
    fun `a user name and a password never go into a request`() {
        assertAddress("https://pod.example/a", "https://alice:secret@pod.example/a")
        assertAddress("https://pod.example/a@b", "https://pod.example/a@b")
        assertAddress("https://evil.example/", "https://pod.example@evil.example/")
    }

    @Test
    fun `a text that is not an address on the web is malformed`() {
        listOf(
            "", "a", "/a/b", "//pod.example/a", "https:", "https://", "https:///a", "https://:443/a",
            "file:///etc/hosts", "ftp://pod.example/a", "urn:uuid:1", "data:text/plain,a", "javascript:alert(1)",
        ).forEach {
            val result = addressOf(it)
            assertIs<SolidError.Malformed>(assertIs<SolidResult.Failure>(result, it).error, it)
        }
    }

    @Test
    fun `the Community Solid Server gives each reserved character of a name an escape`() {
        mapOf(
            "https://pod.example" to "https://pod.example",
            "https://pod.example/a/b.ttl" to "https://pod.example/a/b.ttl",
            "https://pod.example/a+b&c=d,e;f:g@h${'$'}.ttl" to "https://pod.example/a%2Bb%26c%3Dd%2Ce%3Bf%3Ag%40h%24.ttl",
            "https://pod.example/a!b'(c)*~_-" to "https://pod.example/a!b'(c)*~_-",
            "https://pod.example/%61%2bb%27/" to "https://pod.example/a%2Bb'/",
            "https://pod.example/caf%c3%a9%20x" to "https://pod.example/caf%C3%A9%20x",
            "https://pod.example/a%2fb%252f,c%5c" to "https://pod.example/a%2Fb%252F%2Cc%5C",
            "https://pod.example/100%25" to "https://pod.example/100%25",
            "https://pod.example/%ff,a" to "https://pod.example/%ff,a",
            "https://pod.example:8443/a,b?c=,#d,e" to "https://pod.example:8443/a%2Cb",
        ).forEach { (address, escaped) -> assertEquals(escaped, escapedNamesOf(address), address) }
    }
}
