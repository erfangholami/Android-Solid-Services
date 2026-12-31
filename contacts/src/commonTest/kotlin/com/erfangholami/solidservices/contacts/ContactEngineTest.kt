package com.erfangholami.solidservices.contacts

import com.erfangholami.solidservices.contacts.implementation.AddressBookEngine
import com.erfangholami.solidservices.contacts.implementation.ContactEngine
import com.erfangholami.solidservices.contacts.implementation.ContactsPodAccess
import com.erfangholami.solidservices.contacts.implementation.GroupEngine
import com.erfangholami.solidservices.contacts.model.PhoneType
import com.erfangholami.solidservices.contacts.model.contactData
import com.erfangholami.solidservices.contacts.model.rdf.AddressBookRDF
import com.erfangholami.solidservices.contacts.model.rdf.ContactRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupRDF
import com.erfangholami.solidservices.contacts.model.rdf.GroupsIndexRDF
import com.erfangholami.solidservices.contacts.model.rdf.NameEmailIndexRDF
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.InMemoryPodResourceManager
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContactEngineTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val storage = "https://alice.pod/"
    private val bookContainer = "https://alice.pod/datamodule/contacts/b1/"
    private val bookUri = "${bookContainer}index.ttl#this"
    private val peopleUri = "${bookContainer}people.ttl"
    private val groupsUri = "${bookContainer}groups.ttl"
    private val privateIndexUri = "https://alice.pod/settings/privateTypeIndex"
    private val publicIndexUri = "https://alice.pod/settings/publicTypeIndex"
    private val janeWebId = "https://jane.pod/profile/card#me"

    private lateinit var fake: InMemoryPodResourceManager
    private lateinit var contactEngine: ContactEngine
    private lateinit var groupEngine: GroupEngine
    private lateinit var bookEngine: AddressBookEngine

    @BeforeTest
    fun setUp() {
        fake = inMemoryPod(
            webId = webId,
            privateTypeIndexUri = privateIndexUri,
            publicTypeIndexUri = publicIndexUri,
            seedPrivateIndex = { addInstance(VCARD.ADDRESS_BOOK, bookUri) },
        )
        val pod = ContactsPodAccess(fake)
        groupEngine = GroupEngine(pod)
        contactEngine = ContactEngine(pod, groupEngine)
        bookEngine = AddressBookEngine(pod)

        fake.put(
            AddressBookRDF(
                identifier = bookUri,
                contentType = "application/ld+json",
                quads = null,
                headers = null,
            ).apply {
                setOwner(webId)
                setTitle("Contacts")
                setNameEmailIndex(peopleUri)
                setGroupsIndex(groupsUri)
            },
        )
        fake.put(NameEmailIndexRDF(peopleUri))
        fake.put(GroupsIndexRDF(groupsUri))
    }

    private fun createJane() = runBlocking {
        contactEngine.create(
            ownerWebId = webId,
            addressBookUri = bookUri,
            data = contactData {
                fullName = "Jane"
                phone("+31612345678", PhoneType.CELL)
                webId(janeWebId)
            },
        ).getOrThrow()
    }

    @Test
    fun `create registers the contact in the people index and assigns a uid`() = runBlocking<Unit> {
        val created = createJane()
        assertTrue(created.uri.startsWith("${bookContainer}Person/"))
        assertNotNull(created.data.uid)
        assertTrue(created.data.uid!!.startsWith("urn:uuid:"))
        val people = fake.store[peopleUri] as NameEmailIndexRDF
        assertEquals("Jane", people.getContacts(bookUri).single().name)
    }

    @Test
    fun `a picture outside the container of the contact loses its link and stays on the pod`() = runBlocking<Unit> {
        val picture = "https://alice.pod/pictures/jane.jpg"
        val created = createJane()
        val document = fake.store[created.uri] as ContactRDF
        fake.rawPuts[picture] = byteArrayOf(1)

        document.setPhoto(picture)
        val withoutPhoto = contactEngine.removePhoto(webId, created.uri).getOrThrow()
        document.setPhoto("${created.uri.substringBeforeLast('/')}/../../../../../pictures/jane.jpg")
        contactEngine.removePhoto(webId, created.uri).getOrThrow()
        document.setPhoto(picture)
        val withNewPhoto = contactEngine.setPhoto(webId, created.uri, byteArrayOf(2), "image/png").getOrThrow()

        assertNull(withoutPhoto.photoUri)
        assertEquals("${created.uri.substringBeforeLast('/')}/photo.png", withNewPhoto.photoUri)
        assertEquals(emptyList(), fake.deletedUris)
        assertTrue(picture in fake.rawPuts)
    }

    @Test
    fun `a contact that names access rules as its picture loses only the link`() = runBlocking<Unit> {
        val created = createJane()
        val rules = "${created.uri.substringBeforeLast('/')}/.acl"
        (fake.store[created.uri] as ContactRDF).setPhoto(rules)

        val withoutPhoto = contactEngine.removePhoto(webId, created.uri).getOrThrow()

        assertNull(withoutPhoto.photoUri)
        assertEquals(emptyList(), fake.deletedUris)
    }

    @Test
    fun `the photo of a contact with another document name goes beside the document`() = runBlocking<Unit> {
        val contactUri = "${bookContainer}Person/p1/card.ttl#me"
        fake.put(ContactRDF(contactUri).apply { setContactData(contactData { fullName = "Jane" }) })

        val updated = contactEngine.setPhoto(webId, contactUri, byteArrayOf(1), "image/png").getOrThrow()

        assertEquals(setOf("${bookContainer}Person/p1/photo.png"), fake.rawPuts.keys)
        assertEquals("${bookContainer}Person/p1/photo.png", updated.photoUri)
    }

    @Test
    fun `nothing changes when the book names its lists outside its container`() = runBlocking<Unit> {
        val outside = "https://alice.pod/private/diary.ttl"
        val jane = createJane()
        val friends = groupEngine.create(webId, bookUri, "Friends", listOf(jane.uri)).getOrThrow()
        fake.put(NameEmailIndexRDF(outside))
        (fake.store[bookUri] as AddressBookRDF).apply {
            setNameEmailIndex(outside)
            setGroupsIndex(outside)
        }
        val resources = fake.store.keys.toSet()

        val results = listOf(
            contactEngine.create(webId, bookUri, contactData { fullName = "Bob" }),
            contactEngine.update(webId, bookUri, jane.uri, jane.data.copy(fullName = "Jane Renamed")),
            contactEngine.delete(webId, bookUri, jane.uri),
            groupEngine.create(webId, bookUri, "Family", emptyList()),
            groupEngine.delete(webId, bookUri, friends.uri),
        )

        assertEquals(List(results.size) { SolidErrorCode.MALFORMED }, results.map { it.errorOrNull()?.code })
        assertEquals(resources, fake.store.keys.toSet())
        assertEquals(emptyList(), fake.deletedUris)
        assertEquals(emptyList(), (fake.store[outside] as NameEmailIndexRDF).getContacts(bookUri))
    }

    @Test
    fun `a group outside the container of the book stays as it is`() = runBlocking<Unit> {
        val teamUri = "https://alice.pod/private/team.ttl"
        val jane = createJane()
        val team = GroupRDF(teamUri).apply {
            setTitle("Team")
            setIncludesInAddressBook(bookUri)
            addMember(fake.store[jane.uri] as ContactRDF)
        }
        fake.put(team)
        (fake.store[groupsUri] as GroupsIndexRDF).addGroup(bookUri, team)

        contactEngine.update(webId, bookUri, jane.uri, jane.data.copy(fullName = "Jane Renamed")).getOrThrow()
        contactEngine.delete(webId, bookUri, jane.uri).getOrThrow()

        assertEquals(listOf("Jane"), (fake.store[teamUri] as GroupRDF).getContacts().map { it.name })
    }

    @Test
    fun `update refreshes cached names and preserves the photo link`() = runBlocking<Unit> {
        val created = createJane()
        groupEngine.create(webId, bookUri, "Friends", listOf(created.uri)).getOrThrow()
        contactEngine.setPhoto(webId, created.uri, byteArrayOf(1, 2, 3), "image/jpeg")
            .getOrThrow()

        val updated = contactEngine.update(
            ownerWebId = webId,
            addressBookUri = bookUri,
            contactUri = created.uri,
            data = created.data.copy(fullName = "Jane Renamed"),
        ).getOrThrow()

        assertNotNull(updated.photoUri)
        val people = fake.store[peopleUri] as NameEmailIndexRDF
        assertEquals("Jane Renamed", people.getContacts(bookUri).single().name)
        val group = fake.store.values.filterIsInstance<GroupRDF>().single()
        assertEquals("Jane Renamed", group.getContacts().single().name)
    }

    @Test
    fun `delete cleans the people index group memberships and the contact container`() =
        runBlocking {
            val created = createJane()
            groupEngine.create(webId, bookUri, "Friends", listOf(created.uri)).getOrThrow()

            contactEngine.delete(webId, bookUri, created.uri).getOrThrow()

            val people = fake.store[peopleUri] as NameEmailIndexRDF
            assertEquals(0, people.getContacts(bookUri).size)
            val group = fake.store.values.filterIsInstance<GroupRDF>().single()
            assertEquals(0, group.getContacts().size)
            assertTrue(
                fake.deletedUris.any {
                    it.startsWith("${bookContainer}Person/") && it.endsWith("/")
                },
            )
        }

    @Test
    fun `delete of a contact in a shared container keeps the other contacts and the book`() = runBlocking<Unit> {
        val people = "${bookContainer}people/"
        val alice = "${people}alice.ttl#me"
        val bob = "${people}bob.ttl#me"
        val besideTheBook = "${bookContainer}carol.ttl#me"
        val photo = "${people}alice.jpg"
        fake.rawPuts[photo] = byteArrayOf(1)
        val index = fake.store[peopleUri] as NameEmailIndexRDF
        listOf(alice, bob, besideTheBook).forEach { uri ->
            val contact = ContactRDF(uri).apply { setContactData(contactData { fullName = uri.substringAfterLast('/') }) }
            if (uri == alice) contact.setPhoto(photo)
            fake.put(contact)
            index.addContact(bookUri, contact)
        }

        contactEngine.delete(webId, bookUri, alice).getOrThrow()
        contactEngine.delete(webId, bookUri, besideTheBook).getOrThrow()

        assertEquals(listOf("${people}alice.ttl", photo, "${bookContainer}carol.ttl"), fake.deletedUris)
        assertEquals(listOf(bob), index.getContacts(bookUri).map { it.uri })
        assertTrue(bob in fake.store && bookUri in fake.store)
    }

    @Test
    fun `a contact that does not answer is not deleted without its photo`() = runBlocking<Unit> {
        val jane = createJane()
        fake.failures[jane.uri] = SolidError.Network()

        assertEquals(SolidErrorCode.NETWORK, contactEngine.delete(webId, bookUri, jane.uri).errorOrNull()?.code)

        assertEquals(emptyList<String>(), fake.deletedUris)
        assertEquals(listOf(jane.uri), (fake.store[peopleUri] as NameEmailIndexRDF).getContacts(bookUri).map { it.uri })
    }

    @Test
    fun `delete surfaces failure and keeps the index row when the container delete fails`() =
        runBlocking {
            val created = createJane()
            val contactContainer = created.uri.substring(0, created.uri.lastIndexOf('/') + 1)
            fake.failDeletesFor.add(contactContainer)

            val result = contactEngine.delete(webId, bookUri, created.uri)

            assertTrue(result is SolidResult.Failure)
            val people = fake.store[peopleUri] as NameEmailIndexRDF
            assertEquals(1, people.getContacts(bookUri).size)
        }

    @Test
    fun `update without a uid preserves the existing contact uid`() = runBlocking<Unit> {
        val created = createJane()
        val originalUid = created.data.uid
        assertNotNull(originalUid)

        val updated = contactEngine.update(
            ownerWebId = webId,
            addressBookUri = bookUri,
            contactUri = created.uri,
            data = created.data.copy(uid = null, fullName = "Jane Renamed"),
        ).getOrThrow()

        assertEquals(originalUid, updated.data.uid)
    }

    @Test
    fun `findByWebId returns the match with its book and misses cleanly`() = runBlocking<Unit> {
        createJane()
        val match = contactEngine.findByWebId(webId, janeWebId).getOrThrow()
        assertTrue(match.exists())
        assertEquals(bookUri, match.addressBookUri)
        assertEquals(janeWebId, match.contact?.data?.webId())

        val miss = contactEngine.findByWebId(webId, "https://ghost.pod/profile/card#me")
            .getOrThrow()
        assertFalse(miss.exists())
    }

    @Test
    fun `findByWebId fails when a contact does not answer`() = runBlocking<Unit> {
        val jane = createJane()
        fake.failures[jane.uri] = SolidError.Network()

        assertEquals(SolidErrorCode.NETWORK, contactEngine.findByWebId(webId, janeWebId).errorOrNull()?.code)
    }

    @Test
    fun `an address book that is closed does not hide the contacts of the others`() = runBlocking<Unit> {
        createJane()
        val closed = "https://alice.pod/friends/index.ttl#this"
        (fake.store[privateIndexUri] as PrivateTypeIndex).apply {
            removeResource(bookUri)
            addInstance(VCARD.ADDRESS_BOOK, closed)
            addInstance(VCARD.ADDRESS_BOOK, bookUri)
        }
        fake.failures[closed] = SolidError.fromHttp(403)

        assertTrue(contactEngine.findByWebId(webId, janeWebId).getOrThrow().exists())
    }

    @Test
    fun `an entry without a contact does not hide the other contacts`() = runBlocking<Unit> {
        val jane = createJane()
        val gone = contactEngine.create(webId, bookUri, contactData { fullName = "Gone" }).getOrThrow()
        fake.store.remove(gone.uri)

        assertEquals(listOf(jane.uri), contactEngine.list(webId, bookUri).getOrThrow().contacts.map { it.uri })
        assertTrue(contactEngine.findByWebId(webId, janeWebId).getOrThrow().exists())
    }

    @Test
    fun `list fails when one contact does not answer`() = runBlocking<Unit> {
        createJane()
        val slow = contactEngine.create(webId, bookUri, contactData { fullName = "Slow" }).getOrThrow()
        fake.failures[slow.uri] = SolidError.fromHttp(503)

        assertEquals(SolidErrorCode.SERVER_ERROR, contactEngine.list(webId, bookUri).errorOrNull()?.code)
    }

    @Test
    fun `ensureDefault returns the existing private book without creating another`() =
        runBlocking {
            val book = bookEngine.ensureDefault(webId, storage).getOrThrow()
            assertEquals(bookUri, book.uri)
            val typeIndex = fake.store[privateIndexUri] as PrivateTypeIndex
            assertEquals(listOf(bookUri), typeIndex.getInstances(VCARD.ADDRESS_BOOK))
        }

    @Test
    fun `ensureDefault creates a private book when none exists`() = runBlocking<Unit> {
        val typeIndex = fake.store[privateIndexUri] as PrivateTypeIndex
        typeIndex.removeResource(bookUri)

        val book = bookEngine.ensureDefault(webId, storage, title = "Contacts").getOrThrow()
        assertEquals("Contacts", book.title)
        assertTrue(book.uri.startsWith("${storage}datamodule/contacts/"))
        val refreshedIndex = fake.store[privateIndexUri] as PrivateTypeIndex
        assertEquals(listOf(book.uri), refreshedIndex.getInstances(VCARD.ADDRESS_BOOK))
    }

    @Test
    fun `getAll returns empty when the people index is missing`() = runBlocking<Unit> {
        fake.store.remove(peopleUri)
        assertTrue(contactEngine.list(webId, bookUri).getOrThrow().contacts.isEmpty())
    }

    @Test
    fun `getAll returns empty when the address book is missing`() = runBlocking<Unit> {
        fake.store.remove(bookUri)
        assertTrue(contactEngine.list(webId, bookUri).getOrThrow().contacts.isEmpty())
    }

    @Test
    fun `get returns empty contacts and groups when the indexes are missing`() = runBlocking<Unit> {
        fake.store.remove(peopleUri)
        fake.store.remove(groupsUri)
        val book = bookEngine.get(webId, bookUri).getOrThrow()
        assertTrue(book.contacts.isEmpty())
        assertTrue(book.groups.isEmpty())
    }

    @Test
    fun `list returns empty when the type indexes are unreadable`() = runBlocking<Unit> {
        fake.store.remove(privateIndexUri)
        fake.store.remove(publicIndexUri)
        val list = bookEngine.list(webId).getOrThrow()
        assertTrue(list.privateAddressBookUris.isEmpty())
        assertTrue(list.publicAddressBookUris.isEmpty())
    }

    @Test
    fun `list fails when a type index does not answer`() = runBlocking<Unit> {
        for (typeIndex in listOf(privateIndexUri, publicIndexUri)) {
            fake.failures[typeIndex] = SolidError.fromHttp(503)
            assertEquals(SolidErrorCode.SERVER_ERROR, bookEngine.list(webId).errorOrNull()?.code)
            fake.failures.clear()
        }
    }

    @Test
    fun `list writes nothing to a pod without a type index`() = runBlocking<Unit> {
        fake.put(WebId(webId, listOf(RdfQuad(webId, PIM.STORAGE, storage))))
        val before = fake.store.keys.toSet()

        val list = bookEngine.list(webId).getOrThrow()

        assertTrue(list.privateAddressBookUris.isEmpty() && list.publicAddressBookUris.isEmpty())
        assertEquals(before, fake.store.keys.toSet())
        assertTrue(fake.patches.isEmpty())
    }

    @Test
    fun `ensureContainer creates the contacts container and returns the book list`() = runBlocking<Unit> {
        assertFalse(fake.store.containsKey("${storage}datamodule/contacts/"))
        val list = bookEngine.ensureContainer(webId, storage).getOrThrow()
        assertTrue(fake.store.containsKey("${storage}datamodule/contacts/"))
        assertEquals(listOf(bookUri), list.privateAddressBookUris)
    }

    @Test
    fun `create provisions the nested contact containers`() = runBlocking<Unit> {
        assertFalse(fake.store.keys.any { it.endsWith("/Person/") })
        val created = createJane()
        val contactContainer = created.uri.substring(0, created.uri.lastIndexOf('/') + 1)
        assertTrue(fake.store.containsKey(contactContainer))
        assertTrue(fake.store.keys.any { it.endsWith("/Person/") })
    }

    @Test
    fun `book delete removes the whole container and its type-index registration`() = runBlocking<Unit> {
        createJane()
        bookEngine.delete(webId, bookUri).getOrThrow()
        assertTrue(fake.store.keys.none { it.startsWith(bookContainer) })
        val typeIndex = fake.store[privateIndexUri] as PrivateTypeIndex
        assertFalse(typeIndex.getInstances(VCARD.ADDRESS_BOOK).contains(bookUri))
    }

    @Test
    fun `book delete keeps the type-index registration when the container delete fails`() =
        runBlocking {
            createJane()
            fake.failDeletesFor.add(bookContainer)

            val result = bookEngine.delete(webId, bookUri)

            assertTrue(result is SolidResult.Failure)
            val typeIndex = fake.store[privateIndexUri] as PrivateTypeIndex
            assertTrue(typeIndex.getInstances(VCARD.ADDRESS_BOOK).contains(bookUri))
        }

    @Test
    fun `create book provisions the book container`() = runBlocking<Unit> {
        (fake.store[privateIndexUri] as PrivateTypeIndex).removeResource(bookUri)
        val book = bookEngine.ensureDefault(webId, storage, title = "Contacts").getOrThrow()
        val newBookContainer = book.uri.substring(0, book.uri.lastIndexOf('/') + 1)
        assertTrue(fake.store.containsKey(newBookContainer))
        assertTrue(fake.store.containsKey("${storage}datamodule/contacts/"))
    }

    @Test
    fun `findInContainer resolves the contact inside its Person container`() = runBlocking<Unit> {
        val created = createJane()
        val personDir = created.uri.removeSuffix(INDEX_FILE_NAME)
        fake.put(
            SolidContainer(
                personDir,
                "application/ld+json",
                listOf(
                    RdfQuad(personDir, LDP.CONTAINS, "${personDir}index.ttl"),
                    RdfQuad(personDir, LDP.CONTAINS, "${personDir}photo.jpg"),
                ),
            ),
        )

        val found = contactEngine.findInContainer(webId, personDir).getOrThrow()

        assertEquals(created.uri, found.uri)
        assertEquals("Jane", found.fullName)
        assertNull(contactEngine.publicShareTarget(found))
        assertEquals("Jane", contactEngine.displayName(found))
    }

    @Test
    fun `the shareable-entity contract maps a contact to its Person container`() {
        assertEquals(VCARD.INDIVIDUAL, contactEngine.entityTypeIri)
        assertEquals(
            "${bookContainer}Person/u1/",
            contactEngine.shareTarget("${bookContainer}Person/u1/$INDEX_FILE_NAME"),
        )
    }
}
