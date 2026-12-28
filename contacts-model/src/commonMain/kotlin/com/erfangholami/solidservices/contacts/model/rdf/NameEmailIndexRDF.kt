package com.erfangholami.solidservices.contacts.model.rdf

import com.erfangholami.solidservices.contacts.model.Contact
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.rdf.RdfQuad

/**
 * RDF representation of the people (name-email) index document for a Solid address book.
 *
 * The name-email index lists all `vcard:Individual` contact entries belonging to an
 * address book, using `vcard:inAddressBook` triples. It is separate from the address-book
 * root so that the contact list can be loaded and updated independently.
 *
 * An entry is `<contact> vcard:inAddressBook <book>`, as SolidOS writes it. Library versions before
 * 1.0 have the two addresses in the opposite order. This class reads both forms, and writes both, thus
 * SolidOS and the older versions see each contact.
 *
 * Construct from a pod response by passing the parsed quads, or create a new empty
 * instance by supplying only the identifier.
 */
public class NameEmailIndexRDF : SolidRDFResource {

    public constructor(
        identifier: String,
        contentType: String? = null,
        quads: List<RdfQuad>? = null,
        headers: SolidHeaders? = null
    ) : super(identifier, contentType ?: "application/ld+json", quads, headers)

    /**
     * Returns lightweight [Contact] summaries for all contacts belonging to [addressBookUri].
     *
     * Contacts whose `vcard:fn` is missing from this index are silently skipped.
     */
    public fun getContacts(addressBookUri: String): List<Contact> =
        quads
            .filter { it.predicate == VCARD.IN_ADDRESS_BOOK }
            .mapNotNull {
                when (addressBookUri) {
                    it.`object` -> it.subject
                    it.subject -> it.`object`
                    else -> null
                }
            }
            .distinct()
            .mapNotNull { contactUri ->
                findPropertyForSubject(contactUri, VCARD.FN)?.let { Contact(contactUri, it) }
            }

    /**
     * Adds [contact] to this index under [addressBookUri], recording the contact's type and
     * display name inline so the index can be rendered without fetching each contact document.
     * The older entries of this address book get the form of SolidOS too.
     */
    public fun addContact(addressBookUri: String, contact: ContactRDF) {
        val contactUri = contact.getIdentifier()
        addQuad(addressBookUri, VCARD.IN_ADDRESS_BOOK, contactUri, maxNumber = Int.MAX_VALUE)
        findAllPropertiesForSubject(addressBookUri, VCARD.IN_ADDRESS_BOOK).forEach {
            addQuad(it, VCARD.IN_ADDRESS_BOOK, addressBookUri)
        }
        addQuad(contactUri, RDF.TYPE, VCARD.INDIVIDUAL)
        addQuadLiteral(contactUri, VCARD.FN, contact.getFullName(), XSD.STRING)
    }

    /**
     * Rewrites the cached `vcard:fn` for [contactUri] to [newName].
     *
     * @return `true` if the contact is listed in this index and its cached name was
     *   updated, `false` if the contact was not found.
     */
    public fun updateContactName(contactUri: String, newName: String): Boolean {
        val listed = quads.any {
            it.predicate == VCARD.IN_ADDRESS_BOOK && contactUri in listOf(it.subject, it.`object`)
        }
        if (!listed) return false
        addQuadLiteral(contactUri, VCARD.FN, newName, XSD.STRING)
        return true
    }

    /**
     * Removes all index entries for [contactUri] (both the `vcard:inAddressBook` link and
     * the contact's own cached triples).
     *
     * @return `true` if any entries were removed, `false` if the contact was not found.
     */
    public fun removeContact(contactUri: String): Boolean {
        val affected = quads.filter {
            (it.predicate == VCARD.IN_ADDRESS_BOOK && it.`object` == contactUri) ||
                    it.subject == contactUri
        }
        if (affected.isEmpty()) return false
        quads.removeAll { it.subject == contactUri || it.`object` == contactUri }
        return true
    }
}
