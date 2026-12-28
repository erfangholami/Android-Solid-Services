package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.model.access.SolidACLResource
import com.erfangholami.androidsolidservices.shared.model.access.SolidACR
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.typeindex.PrivateTypeIndex
import com.erfangholami.androidsolidservices.shared.model.typeindex.PublicTypeIndex
import com.erfangholami.androidsolidservices.shared.rdf.contacts.AddressBookRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.ContactRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupsIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.NameEmailIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.CatalogRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.GivenSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ReceivedSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareNotificationRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareRequestRDF
import com.erfangholami.androidsolidservices.shared.rdf.tickets.TicketRDF
import com.erfangholami.androidsolidservices.shared.rdf.tickets.TicketsIndexRDF
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class SolidResourceTypesTest {

    private class Note(id: String, type: String, quads: List<RdfQuad>, headers: SolidHeaders) :
        SolidRDFResource(id, type, quads, headers)

    private class Photo(id: String, type: String, body: InputStream, headers: SolidHeaders) :
        SolidNonRDFResource(id, type, body, headers)

    private val address = "https://alice.pod/a/"
    private val quads = listOf(RdfQuad(address, "https://example.org/p", "text", null, null))
    private val headers = SolidHeaders(mapOf("ETag" to listOf("\"1\"")))

    private inline fun <reified T : RDFResource> assertRdf() {
        val factory = assertIs<ResourceFactory.Rdf<T>>(SolidResourceTypes.factoryFor(resourceClass<T>()))

        val resource = factory.create(address, "text/turtle", quads, headers)

        assertEquals<Any>(T::class, resource::class)
        assertEquals(address, resource.getIdentifier())
        assertEquals("text/turtle", resource.getContentType())
        assertEquals("\"1\"", resource.getHeaders()["ETag"])
        assertEquals("text", resource.findPropertyForSubject(address, "https://example.org/p"))
    }

    private inline fun <reified T : NonRDFResource> assertFile() {
        val factory = assertIs<ResourceFactory.File<T>>(SolidResourceTypes.factoryFor(resourceClass<T>()))
        val body = "text".encodeToByteArray().asInputStream()

        val resource = factory.create(address, "text/plain", body, headers)

        assertEquals<Any>(T::class, resource::class)
        assertEquals(address, resource.getIdentifier())
        assertEquals("text/plain", resource.getContentType())
        assertEquals("\"1\"", resource.getHeaders()["ETag"])
        assertSame(body, resource.getEntity())
    }

    @Test
    fun `each type of the library is in the table`() {
        assertRdf<RDFResource>()
        assertRdf<SolidRDFResource>()
        assertRdf<SolidContainer>()
        assertRdf<SolidStorage>()
        assertRdf<WebId>()
        assertRdf<PublicTypeIndex>()
        assertRdf<PrivateTypeIndex>()
        assertRdf<SolidACLResource>()
        assertRdf<SolidACR>()
        assertRdf<AddressBookRDF>()
        assertRdf<NameEmailIndexRDF>()
        assertRdf<GroupsIndexRDF>()
        assertRdf<ContactRDF>()
        assertRdf<GroupRDF>()
        assertRdf<TicketRDF>()
        assertRdf<TicketsIndexRDF>()
        assertRdf<GivenSharesIndexRDF>()
        assertRdf<ReceivedSharesIndexRDF>()
        assertRdf<CatalogRDF>()
        assertRdf<ShareNotificationRDF>()
        assertRdf<ShareRequestRDF>()
        assertFile<NonRDFResource>()
        assertFile<SolidNonRDFResource>()
    }

    @Test
    fun `an app can add a type of its own`() {
        SolidResourceTypes.registerRdf(Note::class, ::Note)
        SolidResourceTypes.registerFile(Photo::class, ::Photo)

        assertRdf<Note>()
        assertFile<Photo>()
    }

    @Test
    fun `an app cannot replace a type of the library`() {
        SolidResourceTypes.registerRdf(WebId::class) { _, _, _, _ -> error("The table of the library comes first.") }

        assertRdf<WebId>()
    }
}
