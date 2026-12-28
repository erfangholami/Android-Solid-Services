package com.erfangholami.solidservices.contacts.implementation

import com.erfangholami.solidservices.contacts.ContactStore
import com.erfangholami.solidservices.contacts.INDEX_FILE_NAME
import com.erfangholami.solidservices.contacts.PEOPLE_DIRECTORY_SUFFIX
import com.erfangholami.solidservices.contacts.model.ContactData
import com.erfangholami.solidservices.contacts.model.ContactMatch
import com.erfangholami.solidservices.contacts.model.ContactPhoto
import com.erfangholami.solidservices.contacts.model.SolidContact
import com.erfangholami.solidservices.contacts.model.SolidContactList
import com.erfangholami.solidservices.contacts.model.rdf.ContactRDF
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.getOrNullIfMissing
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.datamodule.implementation.containerOf
import com.erfangholami.solidservices.datamodule.implementation.deleteOwnAttachment
import com.erfangholami.solidservices.datamodule.implementation.deleteTolerant
import com.erfangholami.solidservices.datamodule.implementation.findEntityInContainer
import com.erfangholami.solidservices.datamodule.implementation.putAttachment
import com.erfangholami.solidservices.datamodule.implementation.readAttachment
import com.erfangholami.solidservices.resources.implementation.casUpdate
import com.erfangholami.solidservices.resources.read
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.uuid.Uuid

internal class ContactEngine(
    private val pod: ContactsPodAccess,
    private val groupEngine: GroupEngine,
) : ContactStore {

    override suspend fun get(
        ownerWebId: String,
        contactUri: String,
    ): SolidResult<SolidContact> = solidCatching {
        SolidContact.createFromRdf(pod.contact(ownerWebId, contactUri))
    }

    override suspend fun findInContainer(
        ownerWebId: String,
        containerUri: String,
    ): SolidResult<SolidContact> = solidCatching {
        val found = findEntityInContainer(
            resourceManager = pod.solidResourceManager,
            ownerWebId = ownerWebId,
            containerUri = containerUri,
            entityTypeIri = VCARD.INDIVIDUAL,
            conventionalDocumentName = INDEX_FILE_NAME.substringBefore('#'),
            subjectFragment = "#" + INDEX_FILE_NAME.substringAfter('#'),
        )
        val raw = found.raw
            ?: return@solidCatching SolidContact.createFromRdf(
                pod.contact(ownerWebId, found.subjectUri),
            )
        SolidContact.createFromRdf(
            ContactRDF(found.subjectUri, raw.getContentType(), raw.getAllQuads(), raw.getHeaders()),
        )
    }

    override suspend fun list(
        ownerWebId: String,
        addressBookUri: String,
    ): SolidResult<SolidContactList> = solidCatching {
        SolidContactList(fetchAll(ownerWebId, addressBookUri))
    }

    override suspend fun create(
        ownerWebId: String,
        addressBookUri: String,
        data: ContactData,
        groupUris: List<String>,
    ): SolidResult<SolidContact> = solidCatching {
        require(data.effectiveFullName().isNotBlank()) {
            "A contact needs at least a name, phone number, or email address"
        }
        val contactId = Uuid.random().toString()
        val bookContainer = containerOf(addressBookUri)
        val contactContainer = "${bookContainer}${PEOPLE_DIRECTORY_SUFFIX}${contactId}/"
        val contactUri = "${contactContainer}${INDEX_FILE_NAME}"
        pod.ensureContainer(ownerWebId, contactContainer)
        val effectiveData =
            if (data.uid == null) data.copy(uid = "urn:uuid:$contactId") else data
        val contactRdf = ContactRDF(contactUri).apply {
            setContactData(effectiveData)
        }
        val created = pod.solidResourceManager.create(ownerWebId, contactRdf).getOrThrow()

        pod.updatePeopleIndex(ownerWebId, addressBookUri) {
            it.addContact(addressBookUri, created)
            true
        }

        groupUris.forEach { groupUri ->
            groupEngine.addMemberInternal(ownerWebId, groupUri, created)
        }
        SolidContact.createFromRdf(created)
    }

    override suspend fun update(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
        data: ContactData,
    ): SolidResult<SolidContact> = solidCatching {
        require(data.effectiveFullName().isNotBlank()) {
            "A contact needs at least a name, phone number, or email address"
        }
        var oldName: String? = null
        val updated = pod.solidResourceManager.casUpdate(
            ownerWebId,
            read = { pod.solidResourceManager.read<ContactRDF>(ownerWebId, contactUri) },
            mutate = { contactRdf ->
                oldName = runCatching { contactRdf.getFullName() }.getOrNull()
                val effectiveData = if (data.uid == null) data.copy(uid = contactRdf.getUid()) else data
                contactRdf.setContactData(effectiveData)
                true
            },
        ).getOrThrow()
        val newName = data.effectiveFullName()
        if (oldName != newName) {
            pod.refreshCachedName(ownerWebId, addressBookUri, contactUri, newName)
        }
        SolidContact.createFromRdf(updated)
    }

    override suspend fun delete(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
    ): SolidResult<SolidContact> = solidCatching {
        val contact = solidCatching {
            SolidContact.createFromRdf(pod.contact(ownerWebId, contactUri))
        }.getOrNullIfMissing()
        val documentUri = contactUri.substringBefore('#')
        val container = containerOf(documentUri)

        if (ownsContainer(ownerWebId, addressBookUri, contactUri, container)) {
            deleteTolerant(pod.solidResourceManager, ownerWebId, container)
        } else {
            deleteTolerant(pod.solidResourceManager, ownerWebId, documentUri)
            contact?.photoUri?.let { deleteOwnAttachment(pod.solidResourceManager, ownerWebId, container, it) }
        }

        var removed = false
        pod.updatePeopleIndex(ownerWebId, addressBookUri) {
            removed = it.removeContact(contactUri)
            removed
        }
        val groupsIndexUri = pod.addressBook(ownerWebId, addressBookUri).getGroupsIndex()
        if (removed && groupsIndexUri != null) {
            pod.groupsIndex(ownerWebId, groupsIndexUri)
                .getGroups(addressBookUri)
                .forEach { groupEngine.removeMemberInternal(ownerWebId, it.uri, contactUri) }
        }
        contact ?: SolidContact(uri = contactUri, data = ContactData())
    }

    override suspend fun setPhoto(
        ownerWebId: String,
        contactUri: String,
        photo: ByteArray,
        contentType: String,
    ): SolidResult<SolidContact> = solidCatching {
        val container = containerOf(contactUri.substringBefore('#'))
        val photoUri = putAttachment(
            resourceManager = pod.solidResourceManager,
            ownerWebId = ownerWebId,
            container = container,
            role = PHOTO_ROLE,
            contentType = contentType,
            body = photo,
        )
        var previous: String? = null
        val updated = pod.solidResourceManager.casUpdate(
            ownerWebId,
            read = { pod.solidResourceManager.read<ContactRDF>(ownerWebId, contactUri) },
            mutate = { contactRdf ->
                previous = contactRdf.getPhotoUrl()
                contactRdf.setPhoto(photoUri)
                true
            },
        ).getOrThrow()
        val previousPhotoUri = previous
        if (previousPhotoUri != null && previousPhotoUri != photoUri) {
            deleteOwnAttachment(pod.solidResourceManager, ownerWebId, container, previousPhotoUri)
        }
        SolidContact.createFromRdf(updated)
    }

    override suspend fun removePhoto(
        ownerWebId: String,
        contactUri: String,
    ): SolidResult<SolidContact> = solidCatching {
        var removedPhoto: String? = null
        val updated = pod.solidResourceManager.casUpdate(
            ownerWebId,
            read = { pod.solidResourceManager.read<ContactRDF>(ownerWebId, contactUri) },
            mutate = { contactRdf ->
                val photoUri = contactRdf.getPhotoUrl()
                if (photoUri == null) {
                    false
                } else {
                    removedPhoto = photoUri
                    contactRdf.removePhoto()
                    true
                }
            },
        ).getOrThrow()
        removedPhoto?.let { photoUri ->
            deleteOwnAttachment(pod.solidResourceManager, ownerWebId, containerOf(contactUri.substringBefore('#')), photoUri)
        }
        SolidContact.createFromRdf(updated)
    }

    override suspend fun getPhoto(
        ownerWebId: String,
        photoUri: String,
    ): SolidResult<ContactPhoto> = solidCatching {
        val attachment = readAttachment(pod.solidResourceManager, ownerWebId, photoUri)
        ContactPhoto(attachment.uri, attachment.contentType, attachment.bytes)
    }

    override suspend fun findByWebId(
        ownerWebId: String,
        webId: String,
    ): SolidResult<ContactMatch> = solidCatching {
        val target = webId.trim()
        val bookUris = pod.readableAddressBooks(ownerWebId, isPrivate = true) + pod.readableAddressBooks(ownerWebId, isPrivate = false)
        for (bookUri in bookUris.distinct()) {
            val contacts = solidCatching { fetchAll(ownerWebId, bookUri) }.getOrNullIfMissing().orEmpty()
            val match = contacts.firstOrNull { it.data.webId()?.trim() == target }
            if (match != null) return@solidCatching ContactMatch(match, bookUri)
        }
        ContactMatch()
    }

    private suspend fun ownsContainer(
        ownerWebId: String,
        addressBookUri: String,
        contactUri: String,
        container: String,
    ): Boolean {
        if (addressBookUri.startsWith(container)) return false
        val others = pod.addressBookOrNull(ownerWebId, addressBookUri)?.getNameEmailIndex()
            ?.let { pod.peopleIndexOrNull(ownerWebId, it) }
            ?.getContacts(addressBookUri)
            .orEmpty()
            .filterNot { it.uri == contactUri }
        return others.none { it.uri.startsWith(container) }
    }

    private suspend fun fetchAll(
        ownerWebId: String,
        addressBookUri: String,
    ): List<SolidContact> {
        val addressBookRdf =
            pod.addressBookOrNull(ownerWebId, addressBookUri) ?: return emptyList()
        val peopleIndexRdf = addressBookRdf.getNameEmailIndex()
            ?.let { pod.peopleIndexOrNull(ownerWebId, it) }
            ?: return emptyList()
        val entries = peopleIndexRdf.getContacts(addressBookUri)
        return coroutineScope {
            entries.map { entry ->
                async {
                    solidCatching { SolidContact.createFromRdf(pod.contact(ownerWebId, entry.uri)) }.getOrNullIfMissing()
                }
            }.awaitAll().filterNotNull()
        }
    }
}

private const val PHOTO_ROLE = "photo"
