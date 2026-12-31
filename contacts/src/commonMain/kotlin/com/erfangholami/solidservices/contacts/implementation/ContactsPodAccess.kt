package com.erfangholami.solidservices.contacts.implementation

import com.erfangholami.solidservices.contacts.model.rdf.AddressBookRDF
import com.erfangholami.solidservices.contacts.model.rdf.ContactRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupsIndexRDF
import com.erfangholami.solidservices.contacts.model.rdf.NameEmailIndexRDF
import com.erfangholami.solidservices.contacts.model.rdf.registerContacts
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.datamodule.implementation.containerOf
import com.erfangholami.solidservices.datamodule.implementation.isPartOfEntity
import com.erfangholami.solidservices.datamodule.implementation.readableInstances
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.implementation.TypeIndexResolver
import com.erfangholami.solidservices.resources.implementation.casUpdate
import com.erfangholami.solidservices.resources.read

internal class ContactsPodAccess(
    val solidResourceManager: SolidResourceManager,
) {

    init {
        SolidResourceTypes.registerContacts()
    }

    suspend fun addressBook(ownerWebId: String, uri: String): AddressBookRDF =
        solidResourceManager.read<AddressBookRDF>(ownerWebId, uri).getOrThrow()

    suspend fun peopleIndex(ownerWebId: String, uri: String): NameEmailIndexRDF =
        solidResourceManager.read<NameEmailIndexRDF>(ownerWebId, uri).getOrThrow()

    suspend fun groupsIndex(ownerWebId: String, uri: String): GroupsIndexRDF =
        solidResourceManager.read<GroupsIndexRDF>(ownerWebId, uri).getOrThrow()

    suspend fun addressBookOrNull(ownerWebId: String, uri: String): AddressBookRDF? =
        solidResourceManager.read<AddressBookRDF>(ownerWebId, uri).dataOrNullIfMissing()

    suspend fun peopleIndexOrNull(ownerWebId: String, uri: String): NameEmailIndexRDF? =
        solidResourceManager.read<NameEmailIndexRDF>(ownerWebId, uri).dataOrNullIfMissing()

    suspend fun groupsIndexOrNull(ownerWebId: String, uri: String): GroupsIndexRDF? =
        solidResourceManager.read<GroupsIndexRDF>(ownerWebId, uri).dataOrNullIfMissing()

    suspend fun ensureContainer(ownerWebId: String, containerUri: String) {
        solidResourceManager.ensureContainer(ownerWebId, containerUri).getOrThrow()
    }

    suspend fun contact(ownerWebId: String, uri: String): ContactRDF =
        solidResourceManager.read<ContactRDF>(ownerWebId, uri).getOrThrow()

    suspend fun group(ownerWebId: String, uri: String): GroupRDF =
        solidResourceManager.read<GroupRDF>(ownerWebId, uri).getOrThrow()

    suspend fun privateTypeIndex(webId: String): PrivateTypeIndex =
        TypeIndexResolver.getPrivateTypeIndex(solidResourceManager, webId)

    suspend fun readableAddressBooks(webId: String, isPrivate: Boolean): List<String> =
        readableInstances(solidResourceManager, webId, VCARD.ADDRESS_BOOK, isPrivate)

    suspend fun refreshCachedName(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
        newName: String,
    ) {
        updatePeopleIndex(ownerWebId, addressBookUri) {
            it.updateContactName(contactUri, newName)
        }
        ownGroups(ownerWebId, addressBookUri).forEach { groupUri ->
            updateGroup(ownerWebId, groupUri) { it.updateMemberName(contactUri, newName) }
        }
    }

    suspend fun requireOwnLists(ownerWebId: String, addressBookUri: String) {
        val book = addressBookOrNull(ownerWebId, addressBookUri) ?: return
        listOfNotNull(book.getNameEmailIndex(), book.getGroupsIndex())
            .forEach { requirePartOfBook(addressBookUri, it) }
    }

    suspend fun ownGroups(ownerWebId: String, addressBookUri: String): List<String> {
        val groupsUri = addressBook(ownerWebId, addressBookUri).getGroupsIndex() ?: return emptyList()
        return groupsIndex(ownerWebId, groupsUri)
            .getGroups(addressBookUri)
            .map { it.uri }
            .filter { isPartOfEntity(containerOf(addressBookUri), it) }
    }

    suspend fun updatePeopleIndex(
        ownerWebId: String,
        addressBookUri: String,
        mutate: (NameEmailIndexRDF) -> Boolean,
    ) {
        val peopleUri = addressBook(ownerWebId, addressBookUri).getNameEmailIndex() ?: return
        requirePartOfBook(addressBookUri, peopleUri)
        solidResourceManager.casUpdate(
            ownerWebId,
            read = { solidResourceManager.read<NameEmailIndexRDF>(ownerWebId, peopleUri) },
            mutate = mutate,
        ).getOrThrow()
    }

    suspend fun updateGroupsIndex(
        ownerWebId: String,
        addressBookUri: String,
        mutate: (GroupsIndexRDF) -> Boolean,
    ) {
        val groupsUri = addressBook(ownerWebId, addressBookUri).getGroupsIndex() ?: return
        requirePartOfBook(addressBookUri, groupsUri)
        solidResourceManager.casUpdate(
            ownerWebId,
            read = { solidResourceManager.read<GroupsIndexRDF>(ownerWebId, groupsUri) },
            mutate = mutate,
        ).getOrThrow()
    }

    suspend fun updateGroup(
        ownerWebId: String,
        groupUri: String,
        mutate: (GroupRDF) -> Boolean,
    ) {
        val uri = groupUri
        solidResourceManager.casUpdate(
            ownerWebId,
            read = { solidResourceManager.read<GroupRDF>(ownerWebId, uri) },
            mutate = mutate,
        ).getOrThrow()
    }

    private fun requirePartOfBook(addressBookUri: String, listUri: String) {
        if (!isPartOfEntity(containerOf(addressBookUri), listUri)) {
            throw SolidError.Malformed("The address book $addressBookUri names a list outside its container: $listUri").asException()
        }
    }

    private fun <T> SolidResult<T>.dataOrNullIfMissing(): T? = when (this) {
        is SolidResult.Success -> value
        is SolidResult.Failure ->
            if (error.code == SolidErrorCode.NOT_FOUND) null else getOrThrow()
    }
}
