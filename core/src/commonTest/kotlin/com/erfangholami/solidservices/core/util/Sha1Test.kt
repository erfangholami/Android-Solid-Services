package com.erfangholami.solidservices.core.util

import kotlin.test.Test
import kotlin.test.assertEquals

class Sha1Test {

    private fun hash(text: String) = sha1(text.encodeToByteArray()).toHexString()

    @Test
    fun `sha1 gives the known results`() {
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", hash(""))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", hash("abc"))
        assertEquals("34aa973cd4c4daa4f61eeb2bdbad27316534016f", hash("a".repeat(1_000_000)))
    }
}
