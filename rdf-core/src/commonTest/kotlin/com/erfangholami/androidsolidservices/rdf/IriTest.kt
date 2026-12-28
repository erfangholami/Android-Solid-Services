package com.erfangholami.androidsolidservices.rdf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IriTest {

    private val base = Iri.parse("http://a/b/c/d;p?q")

    @Test
    fun theNormalExamplesOfRfc3986Resolve() {
        mapOf(
            "g:h" to "g:h", "g" to "http://a/b/c/g", "./g" to "http://a/b/c/g", "g/" to "http://a/b/c/g/",
            "/g" to "http://a/g", "//g" to "http://g", "?y" to "http://a/b/c/d;p?y", "g?y" to "http://a/b/c/g?y",
            "#s" to "http://a/b/c/d;p?q#s", "g#s" to "http://a/b/c/g#s", "g?y#s" to "http://a/b/c/g?y#s",
            ";x" to "http://a/b/c/;x", "g;x" to "http://a/b/c/g;x", "g;x?y#s" to "http://a/b/c/g;x?y#s",
            "" to "http://a/b/c/d;p?q", "." to "http://a/b/c/", "./" to "http://a/b/c/", ".." to "http://a/b/",
            "../" to "http://a/b/", "../g" to "http://a/b/g", "../.." to "http://a/", "../../" to "http://a/",
            "../../g" to "http://a/g",
        ).forEach { (reference, expected) -> assertEquals(expected, base.resolve(reference).toString(), reference) }
    }

    @Test
    fun theAbnormalExamplesOfRfc3986Resolve() {
        mapOf(
            "../../../g" to "http://a/g", "../../../../g" to "http://a/g", "/./g" to "http://a/g", "/../g" to "http://a/g",
            "g." to "http://a/b/c/g.", ".g" to "http://a/b/c/.g", "g.." to "http://a/b/c/g..", "..g" to "http://a/b/c/..g",
            "./../g" to "http://a/b/g", "./g/." to "http://a/b/c/g/", "g/./h" to "http://a/b/c/g/h",
            "g/../h" to "http://a/b/c/h", "g;x=1/./y" to "http://a/b/c/g;x=1/y", "g;x=1/../y" to "http://a/b/c/y",
            "g?y/./x" to "http://a/b/c/g?y/./x", "g?y/../x" to "http://a/b/c/g?y/../x",
            "g#s/./x" to "http://a/b/c/g#s/./x", "g#s/../x" to "http://a/b/c/g#s/../x",
        ).forEach { (reference, expected) -> assertEquals(expected, base.resolve(reference).toString(), reference) }
    }

    @Test
    fun aBaseWithoutAPathGetsOne() {
        assertEquals("https://alice.example/g", Iri.parse("https://alice.example").resolve("g").toString())
    }

    @Test
    fun aRelativeBaseResolvesNothing() {
        assertEquals("g", Iri.parse("b/c").resolve("g").toString())
    }

    @Test
    fun parseKeepsEveryCharacter() {
        listOf(
            "https://alice@pod.example:8443/a b/é?q=1&r#it", "urn:uuid:0f2b", "", "#it", "//host", "?", "a:b?c#", "mailto:a@b.c",
        ).forEach { assertEquals(it, Iri.parse(it).toString()) }
    }

    @Test
    fun thePartsAreAvailable() {
        val iri = Iri.parse("https://alice@pod.example:8443/a?q#it")

        assertEquals("https", iri.scheme)
        assertEquals("pod.example", iri.host)
        assertEquals(8443, iri.port)
        assertEquals("https://alice@pod.example:8443", iri.origin)
        assertEquals("/a", iri.path)
        assertEquals("q", iri.query)
        assertEquals("it", iri.fragment)
        assertEquals("https://alice@pod.example:8443/a?q", iri.withoutFragment().toString())
    }

    @Test
    fun anAddressInBracketsIsAHost() {
        assertEquals("[::1]", Iri.parse("http://[::1]:3000/").host)
        assertEquals(3000, Iri.parse("http://[::1]:3000/").port)
        assertNull(Iri.parse("http://[::1]/").port)
    }

    @Test
    fun onlyASchemeMakesAnIriAbsolute() {
        assertTrue(Iri.isAbsolute("https://a"))
        assertTrue(Iri.isAbsolute("urn:x"))
        assertFalse(Iri.isAbsolute("a/b:c"))
        assertFalse(Iri.isAbsolute("1a:b"))
        assertFalse(Iri.isAbsolute(":b"))
        assertFalse(Iri.isAbsolute("_:b0"))
    }
}
