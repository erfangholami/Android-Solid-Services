package com.erfangholami.solidservices.contacts.implementation

import com.erfangholami.solidservices.contacts.GROUP_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.contacts.GroupStore
import com.erfangholami.solidservices.contacts.model.FullGroup
import com.erfangholami.solidservices.contacts.model.rdf.ContactRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupRDF
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.datamodule.implementation.containerOf
import kotlin.uuid.Uuid

internal class GroupEngine(
    private val pod: ContactsPodAccess,
) : GroupStore {

    override suspend fun create(
        ownerWebId: String,
        addressBookUri: String,
        title: String,
        contactUris: List<String>,
    ): SolidResult<FullGroup> = solidCatching {
        pod.requireOwnLists(ownerWebId, addressBookUri)
        val bookContainer = containerOf(addressBookUri)
        pod.ensureContainer(ownerWebId, "${bookContainer}${GROUP_DIRECTORY_SUFFIX}")
        val groupUri = "${bookContainer}${GROUP_DIRECTORY_SUFFIX}${Uuid.random()}.ttl"
        val groupRdf = GroupRDF(
            identifier = groupUri,
            contentType = "application/ld+json",
            quads = null,
            headers = null,
        ).apply {
            setTitle(title)
            setIncludesInAddressBook(addressBookUri)
        }
        val created = pod.solidResourceManager.create(ownerWebId, groupRdf).getOrThrow()

        val bookIdentifier =
            pod.addressBook(ownerWebId, addressBookUri).getIdentifier()
        pod.updateGroupsIndex(ownerWebId, addressBookUri) {
            it.addGroup(bookIdentifier, created)
            true
        }

        contactUris.forEach { contactUri ->
            addMemberInternal(
                ownerWebId,
                created.getIdentifier(),
                pod.contact(ownerWebId, contactUri),
            )
        }
        FullGroup.createFromRdf(pod.group(ownerWebId, created.getIdentifier()))
    }

    override suspend fun get(
        ownerWebId: String,
        groupUri: String,
    ): SolidResult<FullGroup> = solidCatching {
        FullGroup.createFromRdf(pod.group(ownerWebId, groupUri))
    }

    override suspend fun delete(
        ownerWebId: String,
        addressBookUri: String,
        groupUri: String,
    ): SolidResult<FullGroup> = solidCatching {
        val groupRdf = pod.group(ownerWebId, groupUri)
        var removed = false
        pod.updateGroupsIndex(ownerWebId, addressBookUri) {
            removed = it.removeGroup(groupUri)
            removed
        }
        if (removed) {
            pod.solidResourceManager.delete(ownerWebId, groupRdf).getOrThrow()
        }
        FullGroup.createFromRdf(groupRdf)
    }

    override suspend fun addMember(
        ownerWebId: String,
        groupUri: String,
        contactUri: String,
    ): SolidResult<FullGroup> = solidCatching {
        val contactRdf = pod.contact(ownerWebId, contactUri)
        addMemberInternal(ownerWebId, groupUri, contactRdf)
        FullGroup.createFromRdf(pod.group(ownerWebId, groupUri))
    }

    override suspend fun removeMember(
        ownerWebId: String,
        groupUri: String,
        contactUri: String,
    ): SolidResult<FullGroup> = solidCatching {
        removeMemberInternal(ownerWebId, groupUri, contactUri)
        FullGroup.createFromRdf(pod.group(ownerWebId, groupUri))
    }

    internal suspend fun addMemberInternal(
        ownerWebId: String,
        groupUri: String,
        contact: ContactRDF,
    ) {
        pod.updateGroup(ownerWebId, groupUri) {
            it.addMember(contact)
            true
        }
    }

    internal suspend fun removeMemberInternal(
        ownerWebId: String,
        groupUri: String,
        contactUri: String,
    ) {
        pod.updateGroup(ownerWebId, groupUri) {
            it.removeMember(contactUri)
        }
    }
}
