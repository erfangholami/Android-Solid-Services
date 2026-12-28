package com.erfangholami.androidsolidservices.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PercentEncodingTest {

    private fun encode(text: String, keepEscapes: Boolean) = PercentEncoding.encode(text, keepEscapes) { it in "/-" }

    @Test
    fun `an escape stays or is escaped`() {
        assertEquals("/a%20b%25-%41", encode("/a b%-%41", keepEscapes = true))
        assertEquals("/a%20b%25-%2541", encode("/a b%-%41", keepEscapes = false))
    }

    @Test
    fun `text outside ASCII becomes UTF-8 bytes`() {
        assertEquals("%C3%A9%F0%9F%98%80", encode("é😀", keepEscapes = true))
        assertEquals("é😀", PercentEncoding.decodeOrNull("%C3%A9%f0%9f%98%80"))
    }

    @Test
    fun `decode is the reverse of encode`() {
        val text = "a b/ü%20+😀&=\n"
        assertEquals(text, PercentEncoding.decodeOrNull(encode(text, keepEscapes = false)))
    }

    @Test
    fun `an escape that is not complete or not UTF-8 has no text`() {
        listOf("%", "a%4", "%zz", "%FF", "%E2%82", "%20%").forEach { assertNull(PercentEncoding.decodeOrNull(it), it) }
    }

    @Test
    fun `a query value has no character with a meaning in an address`() {
        assertEquals("https%3A%2F%2Fa.example%2F%3Fb%3D1%262%23it", encodeQueryValue("https://a.example/?b=1&2#it"))
        assertEquals("a%20b%2B%2520%22%3C%3E", encodeQueryValue("a b+%20\"<>"))
        assertEquals("_-!.~'()*", encodeQueryValue("_-!.~'()*"))
    }

    @Test
    fun `a query value comes back unchanged`() {
        listOf("", "a b+c", "100%", "%41", "旅行 😀", "https://alice.pod/a%20b?x=1&y=2#it").forEach {
            assertEquals(it, decodeEscapesOrNull(encodeQueryValue(it)))
        }
        assertNull(decodeEscapesOrNull("100%"))
    }
}
