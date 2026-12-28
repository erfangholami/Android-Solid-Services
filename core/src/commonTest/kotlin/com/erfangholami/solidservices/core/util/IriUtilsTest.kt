package com.erfangholami.solidservices.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IriUtilsTest {

    @Test
    fun `an absolute web address is valid`() {
        listOf(
            "https://alice.pod/profile/card#me",
            "http://localhost:3055/x/",
            "http://[::1]:3000/a",
            "https://alice.pod/café/%C3%A9?q=[1]",
        ).forEach { assertTrue(IriUtils.isValid(it), it) }
    }

    @Test
    fun `other texts are not valid`() {
        listOf(
            "",
            " ",
            "notes/a.ttl",
            "//alice.pod/x",
            "mailto:jane@example.com",
            "urn:uuid:1",
            "HTTPS://alice.pod/x",
            "https://",
            "https://alice.pod/my file.txt",
            "https://alice.pod/100%",
            "https://alice.pod/<x>",
        ).forEach { assertFalse(IriUtils.isValid(it), it) }
    }

    @Test
    fun `a reference is resolved as RFC 3986 describes`() {
        val base = "https://alice.pod/a/b/c?q#f"
        mapOf(
            "d" to "https://alice.pod/a/b/d",
            "../d/" to "https://alice.pod/a/d/",
            "/d" to "https://alice.pod/d",
            "#g" to "https://alice.pod/a/b/c?q#g",
            "" to "https://alice.pod/a/b/c?q",
            "?r" to "https://alice.pod/a/b/c?r",
            "//bob.pod/x" to "https://bob.pod/x",
            "https://bob.pod/x" to "https://bob.pod/x",
        ).forEach { (reference, expected) -> assertEquals(expected, IriUtils.resolve(base, reference), reference) }
    }

    @Test
    fun `the canonical form has one spelling for the same address`() {
        mapOf(
            "HTTPS://Alice.POD/x" to "https://alice.pod/x",
            "https://alice.pod:0443/x" to "https://alice.pod:443/x",
            "https://alice.pod:/x" to "https://alice.pod/x",
            "https://alice.pod/a/./b/../c" to "https://alice.pod/a/c",
            "https://alice.pod/a//b/" to "https://alice.pod/a/b/",
            "https://alice.pod/a/b/.." to "https://alice.pod/a/",
            "https://alice.pod/../a" to "https://alice.pod/a",
            "https://alice.pod/%7Ealice/%41" to "https://alice.pod/~alice/A",
            "https://alice.pod/caf%c3%a9" to "https://alice.pod/café",
            "https://alice.pod/my%20file" to "https://alice.pod/my%20file",
        ).forEach { (iri, expected) ->
            assertEquals(expected, IriUtils.canonical(iri), iri)
            assertEquals(expected, IriUtils.canonical(expected), iri)
        }
    }

    @Test
    fun `an escaped dot segment is a dot segment`() {
        assertEquals("https://alice.pod/private/x", IriUtils.canonical("https://alice.pod/notes/%2e%2E/private/x"))
        assertEquals("https://alice.pod/notes/x", IriUtils.canonical("https://alice.pod/notes/%2E/x"))
    }

    @Test
    fun `the canonical form keeps the differences that matter`() {
        listOf(
            "https://alice.pod/x" to "https://alice.pod/x/",
            "https://alice.pod/x" to "https://alice.pod/X",
            "https://alice.pod/card#me" to "https://alice.pod/card#i",
            "https://alice.pod/card#me" to "https://alice.pod/card",
            "https://alice.pod/a%2Fb" to "https://alice.pod/a/b",
            "https://alice.pod/a%23b" to "https://alice.pod/a#b",
            "https://alice.pod/%FF" to "https://alice.pod/%FE",
            "http://alice.pod/x" to "https://alice.pod/x",
        ).forEach { (a, b) ->
            assertNotEquals(IriUtils.canonical(a), IriUtils.canonical(b), a)
            assertFalse(IriUtils.sameIri(a, b), a)
        }
    }

    @Test
    fun `a text without a scheme and a host has no other canonical form`() {
        listOf("notes/../a", "mailto:Jane@Example.com", "urn:UUID:1", "not an iri", "https://alice.pod/my file", "")
            .forEach { assertEquals(it, IriUtils.canonical(it)) }
    }

    @Test
    fun `sameIri compares the canonical forms`() {
        assertTrue(IriUtils.sameIri("https://Alice.pod/caf%C3%A9#me", "HTTPS://alice.pod/café#me"))
        assertTrue(IriUtils.sameIri("no iri", "no iri"))
    }

    @Test
    fun `the parent of a resource is its container`() {
        assertEquals("https://alice.pod/a/", IriUtils.parentContainer("https://alice.pod/a/b.ttl"))
        assertEquals("https://alice.pod/a/", IriUtils.parentContainer("https://alice.pod/a/b/"))
        assertNull(IriUtils.parentContainer("https://alice.pod/"))
        assertNull(IriUtils.parentContainer("https://alice.pod"))
    }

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
            .forEach { assertNull(IriUtils.sibling("https://alice.pod/a/b.ttl", it), it) }
    }

    @Test
    fun `the address of a document with access rules is known`() {
        listOf(
            "https://alice.pod/notes/.acl",
            "https://alice.pod/notes/a.txt.acl",
            "https://alice.pod/notes/.acr",
            "https://alice.pod/notes/.meta.acl",
            "https://alice.pod/notes/.ACL",
            "https://alice.pod/notes/%2Eacl",
            "https://alice.pod/notes/.%61%63%6c",
            "https://alice.pod/%zz/%2Eacl",
            "https://alice.pod/notes/.a\tcl",
            "https://alice.pod/notes/.acl#owner",
            "https://alice.pod/notes/.acl?x=1",
            "https://alice.pod/notes/._aux/acl",
            "https://alice.pod/notes/?ext=acr",
            "https://alice.pod/notes/a.txt?ext=acl",
            "https://alice.pod/notes/a.txt?v=2&ext=%61cr&w=3",
        ).forEach { assertTrue(IriUtils.isAccessRules(it), it) }
    }

    @Test
    fun `another address is not the address of access rules`() {
        listOf(
            "https://alice.pod/notes/",
            "https://alice.pod/notes/acl",
            "https://alice.pod/notes/oracle",
            "https://alice.pod/notes/a.acls",
            "https://alice.pod/notes/a.acl.txt",
            "https://alice.pod/notes/x.acl/a.txt",
            "https://alice.pod/notes/a.txt#x.acl",
            "https://alice.pod/notes/a.txt?ext=txt",
            "https://alice.pod/notes/a.txt?next=acl",
        ).forEach { assertFalse(IriUtils.isAccessRules(it), it) }
    }

    @Test
    fun `an IRI in angle brackets cannot leave them`() {
        assertEquals("https://alice.pod/a\\u003Eb\\u0020c", IriUtils.escapeIri("https://alice.pod/a>b c"))
        assertEquals("https://alice.pod/é", IriUtils.escapeIri("https://alice.pod/é"))
    }
}
