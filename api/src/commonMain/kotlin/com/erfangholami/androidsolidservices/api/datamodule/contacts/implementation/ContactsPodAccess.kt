package com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation

import com.erfangholami.androidsolidservices.api.datamodule.typeindex.TypeIndexResolver
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.implementation.casUpdate
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.shared.model.typeindex.PrivateTypeIndex
import com.erfangholami.androidsolidservices.shared.model.typeindex.PublicTypeIndex
import com.erfangholami.androidsolidservices.shared.rdf.contacts.AddressBookRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.ContactRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.GroupsIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.contacts.NameEmailIndexRDF
import com.erfangholami.androidsolidservices.shared.result.SolidErrorCode
import com.erfangholami.androidsolidservices.shared.result.SolidResult

internal class ContactsPodAccess(
    val solidResourceManager: SolidResourceManager,
) {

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

    suspend fun publicTypeIndex(webId: String): PublicTypeIndex =
        TypeIndexResolver.getPublicTypeIndex(solidResourceManager, webId)

    suspend fun refreshCachedName(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
        newName: String,
    ) {
        updatePeopleIndex(ownerWebId, addressBookUri) {
            it.updateContactName(contactUri, newName)
        }
        val groupsIndexUri = addressBook(ownerWebId, addressBookUri).getGroupsIndex() ?: return
        val groupsIndexRDF = groupsIndex(ownerWebId, groupsIndexUri)
        groupsIndexRDF.getGroups(addressBookUri).forEach { groupSummary ->
            val groupUri = groupSummary.uri
            solidResourceManager.casUpdate(
                ownerWebId,
                read = { solidResourceManager.read<GroupRDF>(ownerWebId, groupUri) },
                mutate = { it.updateMemberName(contactUri, newName) },
            ).getOrThrow()
        }
    }

    suspend fun updatePeopleIndex(
        ownerWebId: String,
        addressBookUri: String,
        mutate: (NameEmailIndexRDF) -> Boolean,
    ) {
        val peopleUri = addressBook(ownerWebId, addressBookUri).getNameEmailIndex() ?: return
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

    private fun <T> SolidResult<T>.dataOrNullIfMissing(): T? = when (this) {
        is SolidResult.Success -> value
        is SolidResult.Failure ->
            if (error.code == SolidErrorCode.NOT_FOUND) null else getOrThrow()
    }
}
