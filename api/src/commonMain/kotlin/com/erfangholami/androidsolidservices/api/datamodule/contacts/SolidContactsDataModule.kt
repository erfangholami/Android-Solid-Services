package com.erfangholami.androidsolidservices.api.datamodule.contacts

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation.SolidContactsDataModuleImplementation
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.shared.result.SolidResult

/**
 * Facade over the Solid contacts data module, split into three role interfaces:
 * [books] for address books, [contacts] for contact documents and photos, and
 * [groups] for `vcard:Group` membership.
 *
 * Contacts follow the SolidOS vCard layout: address books at
 * `{storage}contacts/{uuid}/index.ttl#this` with `people.ttl` / `groups.ttl`
 * indexes, individual contacts at `Person/{uuid}/index.ttl#this`, and books
 * registered in the user's type index for discovery by other Solid apps.
 *
 * Obtain an instance via [SolidContactsDataModule.getInstance].
 */
public interface SolidContactsDataModule {

    /** Address-book discovery and lifecycle. */
    public val books: AddressBookStore

    /** Contact reads, writes, photos, and WebID lookup. */
    public val contacts: ContactStore

    /** Group lifecycle and membership. */
    public val groups: GroupStore

    /**
     * The containers this module occupies on [ownerWebId]'s pod: one per registered address
     * book, plus the root a new book is allocated in, for each storage of the user. A host uses
     * them to decide whether an address that a call names belongs to the module.
     *
     * A type index that is missing or closed counts as empty. When the pod does not answer, the
     * result is a failure.
     */
    public suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>>

    public companion object {
        /**
         * Returns the application-scoped singleton [SolidContactsDataModule]
         * built on the resource manager of [session], usually the `Authenticator` of the app.
         */
        public fun getInstance(session: SolidSession): SolidContactsDataModule =
            SolidContactsDataModuleImplementation.getInstance(session)

        /**
         * Returns the application-scoped singleton [SolidContactsDataModule]
         * built on [resourceManager].
         */
        public fun getInstance(resourceManager: SolidResourceManager): SolidContactsDataModule =
            SolidContactsDataModuleImplementation.getInstance(resourceManager)
    }
}
