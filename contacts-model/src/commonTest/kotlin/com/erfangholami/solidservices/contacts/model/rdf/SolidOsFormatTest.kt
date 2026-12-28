package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.contacts.model.Contact
import com.erfangholami.solidservices.contacts.model.ContactData
import com.erfangholami.solidservices.contacts.model.URLType
import com.erfangholami.solidservices.contacts.model.UrlEntry
import com.erfangholami.solidservices.core.vocab.OWL
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The documents of an address book as SolidOS writes them, see https://pdsinterop.org/conventions/addressbook/. */
class SolidOsFormatTest {

    private val book = "https://alice.pod/contacts/index.ttl#this"
    private val jane = "https://alice.pod/contacts/Person/jane/index.ttl#this"
    private val john = "https://alice.pod/contacts/Person/john/index.ttl#this"
    private val group = "https://alice.pod/contacts/Group/friends.ttl#this"
    private val janeWebId = "https://jane.example/profile/card#me"

    private fun peopleIndex() = NameEmailIndexRDF(
        "https://alice.pod/contacts/people.ttl",
        quads = listOf(
            RdfQuad(jane, VCARD.IN_ADDRESS_BOOK, book),
            RdfQuad(jane, VCARD.FN, "Jane"),
            RdfQuad(john, VCARD.IN_ADDRESS_BOOK, book),
            RdfQuad(john, VCARD.FN, "John"),
        ),
    )

    private fun contact(uri: String, name: String) = ContactRDF(uri).apply { setFullName(name) }

    @Test
    fun `the index of SolidOS lists its contacts`() {
        assertEquals(listOf(Contact(jane, "Jane"), Contact(john, "John")), peopleIndex().getContacts(book))
        assertEquals(emptyList(), peopleIndex().getContacts("https://alice.pod/other/index.ttl#this"))
    }

    @Test
    fun `a new contact has the relation of SolidOS and the older one`() {
        val index = NameEmailIndexRDF("https://alice.pod/contacts/people.ttl")
        index.addContact(book, contact(jane, "Jane"))
        index.addContact(book, contact(john, "John"))

        assertEquals(listOf(book), index.findAllPropertiesForSubject(jane, VCARD.IN_ADDRESS_BOOK))
        assertEquals(listOf(book), index.findAllPropertiesForSubject(john, VCARD.IN_ADDRESS_BOOK))
        assertEquals(listOf(jane, john), index.findAllPropertiesForSubject(book, VCARD.IN_ADDRESS_BOOK))
        assertEquals(listOf(Contact(jane, "Jane"), Contact(john, "John")), index.getContacts(book))
    }

    @Test
    fun `the index of SolidOS takes a new name and loses a contact`() {
        val index = peopleIndex()

        assertTrue(index.updateContactName(jane, "Jane Doe"))
        assertEquals(listOf(Contact(jane, "Jane Doe"), Contact(john, "John")), index.getContacts(book))

        assertTrue(index.removeContact(jane))
        assertEquals(listOf(Contact(john, "John")), index.getContacts(book))
        assertFalse(index.getAllQuads().any { it.subject == jane || it.`object` == jane })
        assertFalse(index.updateContactName(jane, "Jane"))
    }

    @Test
    fun `the older entries get the relation of SolidOS with the next contact`() {
        val index = NameEmailIndexRDF(
            "https://alice.pod/contacts/people.ttl",
            quads = listOf(RdfQuad(book, VCARD.IN_ADDRESS_BOOK, jane), RdfQuad(jane, VCARD.FN, "Jane")),
        )
        index.addContact(book, contact(john, "John"))

        assertEquals(listOf(book), index.findAllPropertiesForSubject(jane, VCARD.IN_ADDRESS_BOOK))
        assertEquals(listOf(Contact(jane, "Jane"), Contact(john, "John")), index.getContacts(book))
    }

    @Test
    fun `an index with only the older relation still lists its contacts`() {
        val index = NameEmailIndexRDF(
            "https://alice.pod/contacts/people.ttl",
            quads = listOf(RdfQuad(book, VCARD.IN_ADDRESS_BOOK, jane), RdfQuad(jane, VCARD.FN, "Jane")),
        )
        assertEquals(listOf(Contact(jane, "Jane")), index.getContacts(book))
        assertTrue(index.updateContactName(jane, "Jane Doe"))
        assertTrue(index.removeContact(jane))
        assertEquals(emptyList(), index.getAllQuads())
    }

    @Test
    fun `the WebID that SolidOS wrote stays a WebID`() {
        val solidOsWebId = "${VCARD.NAMESPACE}WebID"
        val contact = ContactRDF(
            jane,
            quads = listOf(
                RdfQuad(jane, VCARD.FN, "Jane"),
                RdfQuad(jane, VCARD.URL, "_:b0"),
                RdfQuad("_:b0", RDF.TYPE, solidOsWebId),
                RdfQuad("_:b0", VCARD.VALUE, janeWebId),
            ),
        )
        assertEquals(listOf(UrlEntry(URLType.WebId, janeWebId)), contact.getUrlEntries())
        assertEquals(janeWebId, contact.toContactData().webId())

        contact.setContactData(contact.toContactData())

        val entry = contact.findAllPropertiesForSubject(jane, VCARD.URL).single()
        assertEquals(listOf(VCARD.WEB_ID, solidOsWebId), contact.findAllPropertiesForSubject(entry, RDF.TYPE))
        assertEquals(janeWebId, contact.toContactData().webId())
    }

    @Test
    fun `a new contact has the class of SolidOS for its WebID`() {
        val contact = ContactRDF(jane)
        contact.setContactData(
            ContactData(
                fullName = "Jane",
                urls = listOf(UrlEntry(URLType.WebId, janeWebId), UrlEntry(URLType.Homepage, "https://jane.example")),
            ),
        )
        val (webId, homepage) = contact.findAllPropertiesForSubject(jane, VCARD.URL)

        assertEquals(listOf(VCARD.WEB_ID, "${VCARD.NAMESPACE}WebID"), contact.findAllPropertiesForSubject(webId, RDF.TYPE))
        assertEquals(listOf(VCARD.HOMEPAGE), contact.findAllPropertiesForSubject(homepage, RDF.TYPE))
    }

    @Test
    fun `a member that SolidOS added with its WebID leaves the group`() {
        val friends = GroupRDF(
            group,
            quads = listOf(
                RdfQuad(group, VCARD.FN, "Friends"),
                RdfQuad(group, VCARD.HAS_MEMBER, janeWebId),
                RdfQuad(janeWebId, OWL.SAME_AS, jane),
                RdfQuad(jane, VCARD.FN, "Jane"),
                RdfQuad(group, VCARD.HAS_MEMBER, john),
                RdfQuad(john, VCARD.FN, "John"),
            ),
        )
        assertEquals(listOf(Contact(jane, "Jane"), Contact(john, "John")), friends.getContacts())

        assertTrue(friends.removeMember(jane))
        assertFalse(friends.removeMember(jane))

        assertEquals(listOf(Contact(john, "John")), friends.getContacts())
        assertFalse(friends.getAllQuads().any { janeWebId in listOf(it.subject, it.`object`) || it.subject == jane })
    }
}
