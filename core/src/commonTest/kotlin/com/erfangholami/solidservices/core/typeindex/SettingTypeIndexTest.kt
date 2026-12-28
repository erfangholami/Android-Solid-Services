package com.erfangholami.solidservices.core.typeindex

import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingTypeIndexTest {

    private val uri = "https://alice.pod/settings/privateTypeIndex"
    private val friends = "https://alice.pod/friends/index.ttl#this"
    private val work = "https://alice.pod/work/index.ttl#this"
    private val tickets = "https://alice.pod/tickets/"

    private fun registration(name: String, forClass: String, vararg pointers: Pair<String, String>) =
        listOf(RdfQuad("$uri#$name", Solid.FOR_CLASS, forClass)) + pointers.map { RdfQuad("$uri#$name", it.first, it.second) }

    @Test
    fun `one registration can have more than one resource`() {
        val index = PrivateTypeIndex(
            uri, "text/turtle",
            registration("books", VCARD.ADDRESS_BOOK, Solid.INSTANCE to friends, Solid.INSTANCE to work) +
                registration("tickets", Schema.TICKET, Solid.INSTANCE_CONTAINER to tickets),
            null,
        )

        assertEquals(listOf(friends, work), index.getInstances(VCARD.ADDRESS_BOOK))
        assertEquals(listOf(tickets), index.getInstanceContainers(Schema.TICKET))
        assertFalse(index.containsResource(VCARD.ADDRESS_BOOK), "a class is not a registered resource")
    }

    @Test
    fun `a removed resource leaves the others of its registration`() {
        val index = PrivateTypeIndex(
            uri, "text/turtle",
            registration("books", VCARD.ADDRESS_BOOK, Solid.INSTANCE to friends, Solid.INSTANCE to work),
            null,
        )

        index.removeResource(friends)
        assertEquals(listOf(work), index.getInstances(VCARD.ADDRESS_BOOK))

        index.removeResource(work)
        assertTrue(index.getAllQuads().none { it.subject == "$uri#books" }, "an empty registration goes away")
    }
}
