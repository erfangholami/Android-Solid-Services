package com.erfangholami.androidsolidservices.shared.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IriUtilsTest {

    @Test
    fun `a sibling has the same parent`() {
        val file = "https://alice.pod/a/b.ttl"

        assertEquals("https://alice.pod/a/c.ttl", IriUtils.sibling(file, "c.ttl"))
        assertEquals("https://alice.pod/a/c", IriUtils.sibling(file, "c/"))
        assertEquals("https://alice.pod/a/c/", IriUtils.sibling("https://alice.pod/a/b/", "c"))
        assertEquals("https://alice.pod/a/c/", IriUtils.sibling("https://alice.pod/a/b/", "c/"))
        assertEquals("https://alice.pod/a/..c", IriUtils.sibling(file, "..c"))
        assertNull(IriUtils.sibling("https://alice.pod/", "c"))
    }

    @Test
    fun `a path is not the name of a sibling`() {
        listOf("", " ", "/", "//", ".", "..", "../", "../x", "a/b", "/a", "a//", "%2e%2e", "..%2Fx", "a\\b")
            .forEach { assertNull(it, IriUtils.sibling("https://alice.pod/a/b.ttl", it)) }
    }
}
