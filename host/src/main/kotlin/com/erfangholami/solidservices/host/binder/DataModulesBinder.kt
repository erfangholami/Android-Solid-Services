package com.erfangholami.solidservices.host.binder

import android.os.Parcelable
import com.erfangholami.solidservices.contacts.CONTACTS_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.contacts.SolidContactsDataModule
import com.erfangholami.solidservices.contacts.model.ContactData
import com.erfangholami.solidservices.contacts.model.ContactMatch
import com.erfangholami.solidservices.contacts.model.SolidContactList
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.datamodule.implementation.containerOf
import com.erfangholami.solidservices.datamodule.implementation.isPartOfEntity
import com.erfangholami.solidservices.host.access.AccessCheck
import com.erfangholami.solidservices.host.access.AccessGuard
import com.erfangholami.solidservices.host.access.ModuleRootResolver
import com.erfangholami.solidservices.host.access.Requirement
import com.erfangholami.solidservices.host.access.VerbAccess
import com.erfangholami.solidservices.host.access.VerbTarget
import com.erfangholami.solidservices.host.dispatch.dispatchParcelable
import com.erfangholami.solidservices.ipc.ISolidContactsModule
import com.erfangholami.solidservices.ipc.ISolidDataModulesService
import com.erfangholami.solidservices.ipc.ISolidParcelableCallback
import com.erfangholami.solidservices.ipc.ISolidTicketsModule
import com.erfangholami.solidservices.ipc.grant.AccessLevel
import com.erfangholami.solidservices.ipc.grant.DataModuleId
import com.erfangholami.solidservices.tickets.SolidTicketsDataModule
import com.erfangholami.solidservices.tickets.TICKETS_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.NewTicketImages
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The `ISolidDataModulesService` binder, hosting the contacts and tickets module interfaces.
 *
 * Each verb is checked on its module at [VerbAccess.READ], [VerbAccess.APPEND] or
 * [VerbAccess.WRITE], and then on each address in the call: a read on the address, a change on the
 * container of the address, because an entity owns its container. A read of an address book is a read
 * of its container, because its lists and its contacts are there. A grant on a module covers the
 * containers of the module, thus an app with such a grant cannot name a resource in another place.
 *
 * An address book can also list a contact in another place. The app gets such a contact only when its
 * grant covers the address of the contact.
 *
 * A verb that takes an explicit container is checked on that container instead of the module. A verb
 * that can add a container tells [moduleRoots] to forget the account, so the next check sees it.
 * There is no model translation: the IPC surface speaks the in-process types.
 */
public class DataModulesBinder(
    private val contactsDataModule: SolidContactsDataModule,
    private val ticketsDataModule: SolidTicketsDataModule,
    private val guard: AccessGuard,
    private val moduleRoots: ModuleRootResolver,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ISolidDataModulesService.Stub() {

    override fun getContactsDataModuleInterface(): ISolidContactsModule = contactsModuleInterface

    override fun getTicketsDataModuleInterface(): ISolidTicketsModule = ticketsModuleInterface

    private fun module(webId: String, moduleId: String, level: AccessLevel, addresses: Array<out Requirement>) =
        guard.gate(webId, Requirement(VerbTarget.Module(moduleId), level), *addresses)

    private fun newCollection(webId: String, moduleId: String, place: Place) = when {
        place.container != null -> guard.gate(webId, VerbTarget.Resource(place.container), VerbAccess.APPEND)
        place.storage != null ->
            module(webId, moduleId, VerbAccess.APPEND, arrayOf(append(place.storage + place.rootSuffix)))

        else -> module(webId, moduleId, VerbAccess.APPEND, emptyArray())
    }

    private fun <T : Parcelable> dispatch(
        callback: ISolidParcelableCallback,
        gate: suspend () -> AccessCheck,
        block: suspend () -> SolidResult<T>,
    ) {
        scope.dispatchParcelable(dispatcher, callback, gate, block)
    }

    private fun <T : Parcelable> dispatchThenForget(
        webId: String,
        callback: ISolidParcelableCallback,
        gate: suspend () -> AccessCheck,
        block: suspend () -> SolidResult<T>,
    ) {
        scope.dispatchParcelable(dispatcher, callback, gate) {
            block().also { moduleRoots.invalidate(webId) }
        }
    }

    private val contactsModuleInterface = object : ISolidContactsModule.Stub() {

        private fun contacts(webId: String, level: AccessLevel, vararg addresses: Requirement) =
            module(webId, DataModuleId.CONTACTS, level, addresses)

        private fun newBook(webId: String, place: Place) = newCollection(webId, DataModuleId.CONTACTS, place)

        private suspend fun isInGrant(caller: String?, webId: String, addressBookUri: String?, contactUri: String): Boolean =
            (addressBookUri != null && isPartOfEntity(containerOf(addressBookUri), contactUri)) ||
                guard.check(caller, webId, read(contactUri)) is AccessCheck.Allowed

        override fun listAddressBooks(webId: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.READ)) {
                contactsDataModule.books.list(webId)
            }

        override fun ensureAddressBookContainer(
            webId: String,
            storage: String?,
            container: String?,
            callback: ISolidParcelableCallback,
        ) {
            val place = Place(storage, container, CONTACTS_DIRECTORY_SUFFIX)
            dispatchThenForget(webId, callback, newBook(webId, place)) {
                contactsDataModule.books.ensureContainer(webId, place.storage, place.container)
            }
        }

        override fun getAddressBook(webId: String, addressBookUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.READ, readAll(addressBookUri))) {
                contactsDataModule.books.get(webId, addressBookUri)
            }

        override fun createAddressBook(
            webId: String,
            title: String,
            isPrivate: Boolean,
            storage: String?,
            container: String?,
            callback: ISolidParcelableCallback,
        ) {
            val place = Place(storage, container, CONTACTS_DIRECTORY_SUFFIX)
            dispatchThenForget(webId, callback, newBook(webId, place)) {
                contactsDataModule.books.create(webId, title, isPrivate, place.storage, place.container)
            }
        }

        override fun renameAddressBook(
            webId: String,
            addressBookUri: String,
            newName: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(addressBookUri))) {
            contactsDataModule.books.rename(webId, addressBookUri, newName)
        }

        override fun deleteAddressBook(webId: String, addressBookUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.WRITE, write(addressBookUri))) {
                contactsDataModule.books.delete(webId, addressBookUri)
            }

        override fun ensureDefaultAddressBook(
            webId: String,
            storage: String?,
            title: String,
            callback: ISolidParcelableCallback,
        ) {
            val place = Place(storage, container = null, CONTACTS_DIRECTORY_SUFFIX)
            dispatchThenForget(webId, callback, newBook(webId, place)) {
                contactsDataModule.books.ensureDefault(webId, place.storage, title)
            }
        }

        override fun getContact(webId: String, contactUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.READ, read(contactUri))) {
                contactsDataModule.contacts.get(webId, contactUri)
            }

        override fun listContacts(webId: String, addressBookUri: String, callback: ISolidParcelableCallback) {
            val caller = guard.caller()
            dispatch(callback, contacts(webId, VerbAccess.READ, readAll(addressBookUri))) {
                contactsDataModule.contacts.list(webId, addressBookUri).map { list ->
                    SolidContactList(list.contacts.filter { isInGrant(caller, webId, addressBookUri, it.uri) })
                }
            }
        }

        override fun createContact(
            webId: String,
            addressBookUri: String,
            data: ContactData,
            groupUris: MutableList<String>?,
            callback: ISolidParcelableCallback,
        ) {
            val addresses = listOf(append(addressBookUri)) + groupUris.orEmpty().map(::append)
            dispatch(callback, contacts(webId, VerbAccess.APPEND, *addresses.toTypedArray())) {
                contactsDataModule.contacts.create(webId, addressBookUri, data, groupUris.orEmpty())
            }
        }

        override fun updateContact(
            webId: String,
            addressBookUri: String,
            contactUri: String,
            data: ContactData,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(addressBookUri), write(contactUri))) {
            contactsDataModule.contacts.update(webId, addressBookUri, contactUri, data)
        }

        override fun deleteContact(
            webId: String,
            addressBookUri: String,
            contactUri: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(addressBookUri), write(contactUri))) {
            contactsDataModule.contacts.delete(webId, addressBookUri, contactUri)
        }

        override fun setContactPhoto(
            webId: String,
            contactUri: String,
            photo: ByteArray,
            contentType: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(contactUri))) {
            contactsDataModule.contacts.setPhoto(webId, contactUri, photo, contentType)
        }

        override fun removeContactPhoto(webId: String, contactUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.WRITE, write(contactUri))) {
                contactsDataModule.contacts.removePhoto(webId, contactUri)
            }

        override fun getContactPhoto(webId: String, photoUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.READ, read(photoUri))) {
                contactsDataModule.contacts.getPhoto(webId, photoUri)
            }

        override fun findContactByWebId(webId: String, targetWebId: String, callback: ISolidParcelableCallback) {
            val caller = guard.caller()
            dispatch(callback, contacts(webId, VerbAccess.READ)) {
                contactsDataModule.contacts.findByWebId(webId, targetWebId).map { match ->
                    val contactUri = match.contact?.uri
                    val isReadable = contactUri == null || isInGrant(caller, webId, match.addressBookUri, contactUri)
                    if (isReadable) match else ContactMatch()
                }
            }
        }

        override fun createGroup(
            webId: String,
            addressBookUri: String,
            title: String,
            contactUris: MutableList<String>?,
            callback: ISolidParcelableCallback,
        ) {
            val addresses = listOf(append(addressBookUri)) + contactUris.orEmpty().map(::read)
            dispatch(callback, contacts(webId, VerbAccess.APPEND, *addresses.toTypedArray())) {
                contactsDataModule.groups.create(webId, addressBookUri, title, contactUris.orEmpty())
            }
        }

        override fun getGroup(webId: String, groupUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, contacts(webId, VerbAccess.READ, read(groupUri))) {
                contactsDataModule.groups.get(webId, groupUri)
            }

        override fun deleteGroup(
            webId: String,
            addressBookUri: String,
            groupUri: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(addressBookUri), write(groupUri))) {
            contactsDataModule.groups.delete(webId, addressBookUri, groupUri)
        }

        override fun addGroupMember(
            webId: String,
            groupUri: String,
            contactUri: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(groupUri), read(contactUri))) {
            contactsDataModule.groups.addMember(webId, groupUri, contactUri)
        }

        override fun removeGroupMember(
            webId: String,
            groupUri: String,
            contactUri: String,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, contacts(webId, VerbAccess.WRITE, write(groupUri))) {
            contactsDataModule.groups.removeMember(webId, groupUri, contactUri)
        }
    }

    private val ticketsModuleInterface = object : ISolidTicketsModule.Stub() {

        private fun tickets(webId: String, level: AccessLevel, vararg addresses: Requirement) =
            module(webId, DataModuleId.TICKETS, level, addresses)

        override fun listTickets(webId: String, callback: ISolidParcelableCallback) =
            dispatch(callback, tickets(webId, VerbAccess.READ)) {
                ticketsDataModule.tickets.list(webId)
            }

        override fun getTicket(webId: String, ticketUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, tickets(webId, VerbAccess.READ, read(ticketUri))) {
                ticketsDataModule.tickets.get(webId, ticketUri)
            }

        override fun createTicket(
            webId: String,
            newTicket: NewTicket,
            storage: String?,
            artifact: ByteArray?,
            artifactContentType: String?,
            images: NewTicketImages?,
            isPrivate: Boolean,
            container: String?,
            callback: ISolidParcelableCallback,
        ) {
            val place = Place(storage, container, TICKETS_DIRECTORY_SUFFIX)
            dispatchThenForget(webId, callback, newCollection(webId, DataModuleId.TICKETS, place)) {
                ticketsDataModule.tickets.create(
                    ownerWebId = webId,
                    newTicket = newTicket,
                    storage = place.storage,
                    artifact = artifact,
                    artifactContentType = artifactContentType,
                    images = images,
                    isPrivate = isPrivate,
                    container = place.container,
                )
            }
        }

        override fun updateTicket(
            webId: String,
            ticketUri: String,
            updated: NewTicket,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, tickets(webId, VerbAccess.WRITE, write(ticketUri))) {
            ticketsDataModule.tickets.update(webId, ticketUri, updated)
        }

        override fun putTicketArtifact(
            webId: String,
            ticketUri: String,
            artifact: ByteArray,
            artifactContentType: String,
            images: NewTicketImages?,
            callback: ISolidParcelableCallback,
        ) = dispatch(callback, tickets(webId, VerbAccess.WRITE, write(ticketUri))) {
            ticketsDataModule.tickets.putArtifact(webId, ticketUri, artifact, artifactContentType, images)
        }

        override fun deleteTicket(webId: String, ticketUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, tickets(webId, VerbAccess.WRITE, write(ticketUri))) {
                ticketsDataModule.tickets.delete(webId, ticketUri)
            }

        override fun getTicketArtifact(webId: String, artifactUri: String, callback: ISolidParcelableCallback) =
            dispatch(callback, tickets(webId, VerbAccess.READ, read(artifactUri))) {
                ticketsDataModule.tickets.getArtifact(webId, artifactUri)
            }
    }
}

private class Place(storage: String?, container: String?, val rootSuffix: String) {
    val storage: String? = storage?.let(IriUtils::toContainerIri)
    val container: String? = container?.let(IriUtils::toContainerIri)
}

private fun read(uri: String) = Requirement(VerbTarget.Resource(uri), VerbAccess.READ)

private fun readAll(uri: String) = onContainerOf(uri, VerbAccess.READ)

private fun append(uri: String) = onContainerOf(uri, VerbAccess.APPEND)

private fun write(uri: String) = onContainerOf(uri, VerbAccess.WRITE)

private fun onContainerOf(uri: String, level: AccessLevel) =
    Requirement(VerbTarget.Resource(if (IriUtils.isAccessRules(uri)) uri else containerOf(uri)), level)
