package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.core.resource.RDFResource
import com.erfangholami.solidservices.core.util.toPlainString
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContactForeignTypeTest {

    private val contactUri =
        "https://alice.pod/contacts/b1/Person/p1/index.ttl#this"

    @Test
    fun `ContactRDF keeps a foreign rdf-type already on the subject`() {
        val subject = contactUri
        val contact = ContactRDF(
            contactUri,
            quads = listOf(
                RdfQuad(subject, RDF.TYPE, FOAF.PERSON),
                RdfQuad(subject, VCARD.FN, "Jane", datatype = "http://www.w3.org/2001/XMLSchema#string"),
            ),
        )
        val types = contact.findAllPropertiesForSubject(subject, RDF.TYPE)
        assertTrue(types.contains(VCARD.INDIVIDUAL), "vcard:Individual must be present")
        assertTrue(types.contains(FOAF.PERSON), "foaf:Person must be preserved")
    }

    @Test
    fun `ContactRDF does not duplicate its own type`() {
        val subject = contactUri
        val contact = ContactRDF(
            contactUri,
            quads = listOf(RdfQuad(subject, RDF.TYPE, VCARD.INDIVIDUAL)),
        )
        assertEquals(
            listOf(VCARD.INDIVIDUAL),
            contact.findAllPropertiesForSubject(subject, RDF.TYPE),
        )
    }

    @Test
    fun `foreign type survives a full serialize-reparse round trip`() {
        val subject = contactUri
        val original = ContactRDF(
            contactUri,
            quads = listOf(
                RdfQuad(subject, RDF.TYPE, FOAF.PERSON),
                RdfQuad(subject, VCARD.FN, "Jane", datatype = "http://www.w3.org/2001/XMLSchema#string"),
            ),
        )
        val json = original.getEntity().toPlainString()
        val quads = RDFResource.parseJsonLd(json, contactUri.substringBefore('#'))
        val reparsed = ContactRDF(contactUri, quads = quads)
        val types = reparsed.findAllPropertiesForSubject(subject, RDF.TYPE)
        assertTrue(types.contains(VCARD.INDIVIDUAL))
        assertTrue(types.contains(FOAF.PERSON))
    }
}
