package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals

class RdfMergeTest {

    private val alice = "https://alice.example/card#me"

    @Test
    fun aBlankNodeStaysTheNodeOfItsOwnDocument() {
        val card = listOf(RdfQuad(alice, "urn:phone", "_:b0"), RdfQuad("_:b0", "urn:value", "tel:1"))
        val extended = listOf(RdfQuad(alice, "urn:email", "_:b0", graph = "_:b0"), RdfQuad("_:b0", "urn:value", "mailto:a@b.example"))

        assertEquals(
            card + RdfQuad(alice, "urn:email", "_:m0", graph = "_:m0") + RdfQuad("_:m0", "urn:value", "mailto:a@b.example"),
            card.mergedWith(extended),
        )
    }

    @Test
    fun aNewLabelIsNotInUseInOneOfTheDocuments() {
        val first = listOf(RdfQuad("_:b0", "urn:p", "_:m0"))
        val second = listOf(RdfQuad("_:b0", "urn:p", "_:m1"), RdfQuad("_:m0", "urn:p", "_:own"))

        assertEquals(
            first + RdfQuad("_:m2", "urn:p", "_:m1") + RdfQuad("_:m3", "urn:p", "_:own"),
            first.mergedWith(second),
        )
    }

    @Test
    fun aStatementOfBothDocumentsComesOnce() {
        val name = RdfQuad(alice, "urn:name", "Alice", "http://www.w3.org/2001/XMLSchema#string")
        val label = RdfQuad(alice, "urn:name", "_:b0", "http://www.w3.org/2001/XMLSchema#string")

        assertEquals(listOf(name, label), listOf(name, label).mergedWith(listOf(label, name)))
    }
}
