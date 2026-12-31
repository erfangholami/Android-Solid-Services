package com.erfangholami.solidservices.datamodule.implementation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PodCollectionsTest {

    private val container = "https://alice.pod/notes/"

    @Test
    fun `the container of a document does not depend on the fragment`() {
        listOf(container, "${container}a.ttl", "${container}a.ttl#this", "${container}a.ttl#/private/b")
            .forEach { assertEquals(container, containerOf(it)) }
    }

    @Test
    fun `a resource in the container is a part of the entity`() {
        listOf("${container}a.jpg", "${container}people/b.ttl#me", "http://alice.pod/notes/a.jpg")
            .forEach { assertTrue(isPartOfEntity(container, it), it) }
        assertTrue(isPartOfEntity("https://alice.pod/My Contacts/b1/", "https://alice.pod/My%20Contacts/b1/people.ttl"))
        assertTrue(isPartOfEntity("https://alice.pod/My%20Contacts/b1/", "https://alice.pod/My Contacts/b1/people.ttl"))
    }

    @Test
    fun `a resource outside the container and a document with access rules are not a part of the entity`() {
        listOf(
            container,
            "https://alice.pod/notes-old/a.jpg",
            "${container}../private/a.jpg",
            "$container%2e%2e/private/a.jpg",
            "$container%2E./private/a.jpg",
            "${container}b/..%2F..%2F../private/a.jpg",
            "$container\\..\\..\\private\\a.jpg",
            "https://bob.pod/notes/a.jpg",
            "$container.acl",
            "${container}a.jpg.acr",
            "$container?ext=acl",
        ).forEach { assertFalse(isPartOfEntity(container, it), it) }
    }
}
