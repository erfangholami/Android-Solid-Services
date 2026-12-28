package com.erfangholami.solidservices.contacts

import com.erfangholami.solidservices.contacts.model.ContactData
import com.erfangholami.solidservices.contacts.model.ContactMatch
import com.erfangholami.solidservices.contacts.model.ContactPhoto
import com.erfangholami.solidservices.contacts.model.SolidContact
import com.erfangholami.solidservices.contacts.model.SolidContactList
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.datamodule.ShareableEntityStore

/**
 * Reads and writes the contacts of a pod user.
 *
 * Contacts are `vcard:Individual` documents inside an address book's container;
 * their writable state is the [ContactData] snapshot (build it with the
 * `contactData {}` DSL or derive it from an existing contact with `buildUpon {}`).
 *
 * Contacts are shareable data identities ([ShareableEntityStore]): a person-to-person share
 * grants on the contact's `Person/{uuid}/` container ([shareTarget]), which covers the vCard
 * document and its photo in one authorization; contacts have no anyone-with-the-link form
 * ([publicShareTarget] is always `null`), and a receiver resolves the contact inside a shared
 * container via [findInContainer].
 */
public interface ContactStore : ShareableEntityStore<SolidContact> {

    override val entityTypeIri: String
        get() = VCARD.INDIVIDUAL

    override fun shareTarget(entityUri: String): String =
        if (entityUri.endsWith("/$INDEX_FILE_NAME")) {
            entityUri.removeSuffix(INDEX_FILE_NAME)
        } else {
            entityUri.substringBefore('#')
        }

    override fun publicShareTarget(entity: SolidContact): String? = null

    override fun displayName(entity: SolidContact): String? =
        entity.fullName.takeIf { it.isNotBlank() }

    /** Reads the contact at [contactUri] with its complete vCard detail. */
    public suspend fun get(
        ownerWebId: String,
        contactUri: String,
    ): SolidResult<SolidContact>

    /**
     * Lists every contact of the address book at [addressBookUri] with full detail.
     * Contact documents are fetched concurrently.
     *
     * A contact that is missing, closed or broken is left out. The result is a failure when one contact
     * does not answer, thus a contact that is not in the list is not in the address book.
     */
    public suspend fun list(
        ownerWebId: String,
        addressBookUri: String,
    ): SolidResult<SolidContactList>

    /**
     * Creates a contact from [data] in the address book at [addressBookUri], optionally
     * adding it to the groups in [groupUris]. When [ContactData.uid] is absent, a
     * `urn:uuid:` identifier is assigned. Fails when [data] resolves to no display name.
     */
    public suspend fun create(
        ownerWebId: String,
        addressBookUri: String,
        data: ContactData,
        groupUris: List<String> = emptyList(),
    ): SolidResult<SolidContact>

    /**
     * Rewrites the contact at [contactUri] from [data] with replace semantics:
     * properties absent from [data] are removed (the photo link is preserved — manage
     * it via [setPhoto] / [removePhoto]). When the display name changes, the address
     * book's people index and the cached member names in the book's groups are
     * refreshed to match.
     *
     * The persistent identifier (`vcard:hasUID`) is library-managed unless overridden:
     * when [ContactData.uid] is `null`, the contact's existing UID is carried forward
     * rather than removed; supply an explicit value to change it.
     *
     * @param addressBookUri The address book the contact belongs to (the contact
     *   document itself carries no back-link; only the book's people index does).
     */
    public suspend fun update(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
        data: ContactData,
    ): SolidResult<SolidContact>

    /**
     * Deletes the contact at [contactUri] from the address book at [addressBookUri]:
     * its people-index entry, its group memberships, and its whole `Person/{uuid}/`
     * container (including any photo binary). When the container also holds another contact or the
     * address book, only the document and the photo of this contact go. Returns the removed contact.
     */
    public suspend fun delete(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
    ): SolidResult<SolidContact>

    /**
     * Uploads (or overwrites) the contact's photo as a binary resource next to the
     * contact document and links it via `vcard:hasPhoto`. Deletes the previous photo when it
     * lies in the container of the contact.
     */
    public suspend fun setPhoto(
        ownerWebId: String,
        contactUri: String,
        photo: ByteArray,
        contentType: String,
    ): SolidResult<SolidContact>

    /**
     * Removes the contact's `vcard:hasPhoto` link, and deletes the photo binary when it lies in the
     * container of the contact. A picture in another place is not a part of the contact, thus it stays.
     */
    public suspend fun removePhoto(
        ownerWebId: String,
        contactUri: String,
    ): SolidResult<SolidContact>

    /** Downloads the photo binary at [photoUri] (a `vcard:hasPhoto` target). */
    public suspend fun getPhoto(
        ownerWebId: String,
        photoUri: String,
    ): SolidResult<ContactPhoto>

    /**
     * Looks for a contact whose WebId-typed `vcard:url` equals [webId] across every
     * address book of [ownerWebId]. Intended for duplicate detection before adding a
     * scanned Solid profile. Costs one fetch per contact (O(books × contacts)).
     *
     * An address book or a contact that is missing, closed or broken is left out. The result is a
     * failure when one of them does not answer, thus "no match" means that there is no such contact.
     */
    public suspend fun findByWebId(
        ownerWebId: String,
        webId: String,
    ): SolidResult<ContactMatch>
}
