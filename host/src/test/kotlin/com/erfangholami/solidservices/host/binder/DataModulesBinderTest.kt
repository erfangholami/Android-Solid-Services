package com.erfangholami.solidservices.host.binder

import com.erfangholami.solidservices.contacts.AddressBookStore
import com.erfangholami.solidservices.contacts.ContactStore
import com.erfangholami.solidservices.contacts.GroupStore
import com.erfangholami.solidservices.contacts.SolidContactsDataModule
import com.erfangholami.solidservices.contacts.model.ContactMatch
import com.erfangholami.solidservices.contacts.model.SolidContact
import com.erfangholami.solidservices.contacts.model.SolidContactList
import com.erfangholami.solidservices.contacts.model.contactData
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.host.access.AccessGuard
import com.erfangholami.solidservices.host.access.ModuleRootResolver
import com.erfangholami.solidservices.host.access.ScopedAccessPolicy
import com.erfangholami.solidservices.host.access.VerbTarget
import com.erfangholami.solidservices.host.testing.ALICE
import com.erfangholami.solidservices.host.testing.CALLER
import com.erfangholami.solidservices.host.testing.CapturingCallback
import com.erfangholami.solidservices.host.testing.FakeHostSession
import com.erfangholami.solidservices.host.testing.FakeModuleRoots
import com.erfangholami.solidservices.host.testing.InMemoryGrantStore
import com.erfangholami.solidservices.host.testing.Outcome
import com.erfangholami.solidservices.host.testing.Recorder
import com.erfangholami.solidservices.host.testing.RecordingPolicy
import com.erfangholami.solidservices.host.testing.VerbTable
import com.erfangholami.solidservices.host.testing.entry
import com.erfangholami.solidservices.host.testing.grant
import com.erfangholami.solidservices.host.testing.recording
import com.erfangholami.solidservices.host.testing.verb
import com.erfangholami.solidservices.ipc.ExceptionsErrorCode
import com.erfangholami.solidservices.ipc.grant.AccessLevel
import com.erfangholami.solidservices.ipc.grant.DataModuleId
import com.erfangholami.solidservices.ipc.grant.GrantTarget
import com.erfangholami.solidservices.ipc.parcelable
import com.erfangholami.solidservices.tickets.SolidTicketsDataModule
import com.erfangholami.solidservices.tickets.TicketStore
import com.erfangholami.solidservices.tickets.model.NewTicket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Module verbs are checked on their module at View, Add or Edit, and then on each address in the
 * call; a verb that takes an explicit container is checked on that container instead; and a verb
 * that can add a container tells the root resolver to forget the account.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class DataModulesBinderTest {

    private val session = FakeHostSession()
    private val policy = RecordingPolicy()
    private val recorder = Recorder()
    private val roots = FakeModuleRoots()
    private val scope = CoroutineScope(SupervisorJob())

    private val contactsModule = contactsModule(listed = emptyList(), found = ContactMatch())

    private fun contactsModule(listed: List<SolidContact>, found: ContactMatch) = object : SolidContactsDataModule {
        override val books: AddressBookStore = recording(recorder)
        override val contacts: ContactStore = recording(
            recorder,
            mapOf("list" to SolidResult.Success(SolidContactList(listed)), "findByWebId" to SolidResult.Success(found)),
        )
        override val groups: GroupStore = recording(recorder)
        override suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>> = SolidResult.Success(emptyList())
    }

    private val ticketsModule = object : SolidTicketsDataModule {
        override val tickets: TicketStore = recording(recorder)
        override suspend fun rootContainers(ownerWebId: String): SolidResult<List<String>> = SolidResult.Success(emptyList())
    }

    private val binder = DataModulesBinder(
        contactsModule,
        ticketsModule,
        AccessGuard(session, policy) { CALLER },
        roots,
        scope,
        Dispatchers.Default,
    )
    private val contacts = binder.contactsDataModuleInterface
    private val tickets = binder.ticketsDataModuleInterface

    private val bookContainer = "https://alice.pod/datamodule/contacts/b1/"
    private val contactContainer = "${bookContainer}Person/p1/"
    private val groupContainer = "${bookContainer}Group/"
    private val ticketContainer = "https://alice.pod/datamodule/tickets/t1/"
    private val book = "${bookContainer}index.ttl#this"
    private val contact = "${contactContainer}index.ttl#this"
    private val photo = "${contactContainer}photo.png"
    private val group = "${groupContainer}g1.ttl"
    private val ticket = "${ticketContainer}ticket#this"
    private val artifact = "${ticketContainer}artifact.pdf"
    private val data = contactData { fullName = "Jane Doe" }

    private fun contactsAt(level: AccessLevel) = VerbTarget.Module(DataModuleId.CONTACTS) to level
    private fun ticketsAt(level: AccessLevel) = VerbTarget.Module(DataModuleId.TICKETS) to level
    private fun viewOf(uri: String) = VerbTarget.Resource(uri) to AccessLevel.VIEW
    private fun addTo(container: String) = VerbTarget.Resource(container) to AccessLevel.ADD
    private fun editOf(container: String) = VerbTarget.Resource(container) to AccessLevel.EDIT

    private fun single(call: (CapturingCallback) -> Unit): Outcome = CapturingCallback().also(call).await()

    private val verbs = listOf(
        verb("listAddressBooks", contactsAt(AccessLevel.VIEW), managerVerb = "list") { single { contacts.listAddressBooks(ALICE, it) } },
        verb("ensureAddressBookContainer", contactsAt(AccessLevel.ADD), managerVerb = "ensureContainer") {
            single { contacts.ensureAddressBookContainer(ALICE, null, null, it) }
        },
        verb("getAddressBook", contactsAt(AccessLevel.VIEW), viewOf(bookContainer), managerVerb = "get") { single { contacts.getAddressBook(ALICE, book, it) } },
        verb("createAddressBook", contactsAt(AccessLevel.ADD), managerVerb = "create") {
            single { contacts.createAddressBook(ALICE, "Friends", true, null, null, it) }
        },
        verb("renameAddressBook", contactsAt(AccessLevel.EDIT), editOf(bookContainer), managerVerb = "rename") {
            single { contacts.renameAddressBook(ALICE, book, "Family", it) }
        },
        verb("deleteAddressBook", contactsAt(AccessLevel.EDIT), editOf(bookContainer), managerVerb = "delete") {
            single { contacts.deleteAddressBook(ALICE, book, it) }
        },
        verb("ensureDefaultAddressBook", contactsAt(AccessLevel.ADD), managerVerb = "ensureDefault") {
            single { contacts.ensureDefaultAddressBook(ALICE, null, "Contacts", it) }
        },
        verb("getContact", contactsAt(AccessLevel.VIEW), viewOf(contact), managerVerb = "get") { single { contacts.getContact(ALICE, contact, it) } },
        verb("listContacts", contactsAt(AccessLevel.VIEW), viewOf(bookContainer), managerVerb = "list") { single { contacts.listContacts(ALICE, book, it) } },
        verb("createContact", contactsAt(AccessLevel.ADD), addTo(bookContainer), addTo(groupContainer), managerVerb = "create") {
            single { contacts.createContact(ALICE, book, data, mutableListOf(group), it) }
        },
        verb("updateContact", contactsAt(AccessLevel.EDIT), editOf(bookContainer), editOf(contactContainer), managerVerb = "update") {
            single { contacts.updateContact(ALICE, book, contact, data, it) }
        },
        verb("deleteContact", contactsAt(AccessLevel.EDIT), editOf(bookContainer), editOf(contactContainer), managerVerb = "delete") {
            single { contacts.deleteContact(ALICE, book, contact, it) }
        },
        verb("setContactPhoto", contactsAt(AccessLevel.EDIT), editOf(contactContainer), managerVerb = "setPhoto") {
            single { contacts.setContactPhoto(ALICE, contact, byteArrayOf(), "image/png", it) }
        },
        verb("removeContactPhoto", contactsAt(AccessLevel.EDIT), editOf(contactContainer), managerVerb = "removePhoto") {
            single { contacts.removeContactPhoto(ALICE, contact, it) }
        },
        verb("getContactPhoto", contactsAt(AccessLevel.VIEW), viewOf(photo), managerVerb = "getPhoto") {
            single { contacts.getContactPhoto(ALICE, photo, it) }
        },
        verb("findContactByWebId", contactsAt(AccessLevel.VIEW), managerVerb = "findByWebId") {
            single { contacts.findContactByWebId(ALICE, "https://bob.pod/profile/card#me", it) }
        },
        verb("createGroup", contactsAt(AccessLevel.ADD), addTo(bookContainer), viewOf(contact), managerVerb = "create") {
            single { contacts.createGroup(ALICE, book, "Team", mutableListOf(contact), it) }
        },
        verb("getGroup", contactsAt(AccessLevel.VIEW), viewOf(group), managerVerb = "get") { single { contacts.getGroup(ALICE, group, it) } },
        verb("deleteGroup", contactsAt(AccessLevel.EDIT), editOf(bookContainer), editOf(groupContainer), managerVerb = "delete") {
            single { contacts.deleteGroup(ALICE, book, group, it) }
        },
        verb("addGroupMember", contactsAt(AccessLevel.EDIT), editOf(groupContainer), viewOf(contact), managerVerb = "addMember") {
            single { contacts.addGroupMember(ALICE, group, contact, it) }
        },
        verb("removeGroupMember", contactsAt(AccessLevel.EDIT), editOf(groupContainer), managerVerb = "removeMember") {
            single { contacts.removeGroupMember(ALICE, group, contact, it) }
        },
        verb("listTickets", ticketsAt(AccessLevel.VIEW), managerVerb = "list") { single { tickets.listTickets(ALICE, it) } },
        verb("getTicket", ticketsAt(AccessLevel.VIEW), viewOf(ticket), managerVerb = "get") { single { tickets.getTicket(ALICE, ticket, it) } },
        verb("createTicket", ticketsAt(AccessLevel.ADD), managerVerb = "create") {
            single { tickets.createTicket(ALICE, NewTicket(title = "Concert"), null, null, null, null, true, null, it) }
        },
        verb("updateTicket", ticketsAt(AccessLevel.EDIT), editOf(ticketContainer), managerVerb = "update") {
            single { tickets.updateTicket(ALICE, ticket, NewTicket(title = "Concert"), it) }
        },
        verb("putTicketArtifact", ticketsAt(AccessLevel.EDIT), editOf(ticketContainer), managerVerb = "putArtifact") {
            single { tickets.putTicketArtifact(ALICE, ticket, byteArrayOf(), "application/pdf", null, it) }
        },
        verb("deleteTicket", ticketsAt(AccessLevel.EDIT), editOf(ticketContainer), managerVerb = "delete") {
            single { tickets.deleteTicket(ALICE, ticket, it) }
        },
        verb("getTicketArtifact", ticketsAt(AccessLevel.VIEW), viewOf(artifact), managerVerb = "getArtifact") {
            single { tickets.getTicketArtifact(ALICE, artifact, it) }
        },
    )

    private val table = VerbTable(policy, recorder, verbs)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `every verb asks for its level on its module and on its addresses, then reaches the store`() {
        table.assertEveryVerbIsGuardedAndReachesItsManager()
    }

    @Test
    fun `a denied verb answers with the policy's code and never reaches the store`() {
        table.assertEveryDeniedVerbStopsBeforeItsManager()
    }

    @Test
    fun `an explicit container is checked as a resource instead of the module`() {
        val custom = "https://alice.pod/custom/"

        single { contacts.createAddressBook(ALICE, "Friends", true, null, custom, it) }
        single { tickets.createTicket(ALICE, NewTicket(title = "Concert"), null, null, null, null, true, custom, it) }

        assertEquals(
            listOf(VerbTarget.Resource(custom) to AccessLevel.ADD, VerbTarget.Resource(custom) to AccessLevel.ADD),
            policy.checks.map { it.target to it.level },
        )
    }

    @Test
    fun `an explicit container without a slash at the end is a container`() {
        single { contacts.ensureAddressBookContainer(ALICE, null, "https://alice.pod/custom", it) }

        assertEquals(listOf(addTo("https://alice.pod/custom/")), policy.checks.map { it.target to it.level })
    }

    @Test
    fun `an explicit storage is checked at the place of the module in it`() {
        single { contacts.ensureDefaultAddressBook(ALICE, "https://alice.pod/second", "Contacts", it) }
        single { tickets.createTicket(ALICE, NewTicket(title = "Concert"), "https://alice.pod/second/", null, null, null, true, null, it) }

        assertEquals(
            listOf(
                contactsAt(AccessLevel.ADD),
                addTo("https://alice.pod/second/datamodule/contacts/"),
                ticketsAt(AccessLevel.ADD),
                addTo("https://alice.pod/second/datamodule/tickets/"),
            ),
            policy.checks.map { it.target to it.level },
        )
    }

    @Test
    fun `an app with a grant on a module cannot name a resource outside the module`() {
        val moduleRoots = FakeModuleRoots(mapOf(DataModuleId.CONTACTS to listOf(bookContainer), DataModuleId.TICKETS to listOf(ticketContainer)))
        val grants = InMemoryGrantStore(
            listOf(
                grant(
                    entry(GrantTarget.Module(DataModuleId.CONTACTS), AccessLevel.FULL),
                    entry(GrantTarget.Module(DataModuleId.TICKETS), AccessLevel.FULL),
                    entry(GrantTarget.Resource(GRANTED_FILE), AccessLevel.FULL),
                ),
            ),
        )
        val guarded = AccessGuard(session, ScopedAccessPolicy(grants, moduleRoots)) { CALLER }
        val scoped = DataModulesBinder(contactsModule, ticketsModule, guarded, moduleRoots, scope, Dispatchers.Default)
        val books = scoped.contactsDataModuleInterface
        val wallet = scoped.ticketsDataModuleInterface
        val calls = mapOf<String, (CapturingCallback) -> Unit>(
            "read a file as a photo" to { books.getContactPhoto(ALICE, SECRET, it) },
            "read a file as an artifact" to { wallet.getTicketArtifact(ALICE, SECRET, it) },
            "read a file on another pod" to { books.getContactPhoto(ALICE, "https://bob.pod/shared/a.jpg", it) },
            "leave the module with dots" to { books.getContact(ALICE, "$bookContainer../../../private/secret.ttl", it) },
            "delete a container as a book" to { books.deleteAddressBook(ALICE, "https://alice.pod/private/index.ttl#this", it) },
            "delete a container as a contact" to { books.deleteContact(ALICE, book, "https://alice.pod/private/index.ttl#this", it) },
            "delete a container as a ticket" to { wallet.deleteTicket(ALICE, "https://alice.pod/private/ticket#this", it) },
            "delete the container of a granted file" to { wallet.deleteTicket(ALICE, GRANTED_FILE, it) },
            "write a photo beside a granted file" to { books.setContactPhoto(ALICE, GRANTED_FILE, byteArrayOf(), "image/png", it) },
            "write into a foreign group" to { books.createContact(ALICE, book, data, mutableListOf("https://alice.pod/private/g.ttl"), it) },
            "make a book in a foreign storage" to { books.createAddressBook(ALICE, "Friends", true, "https://alice.pod/private/", null, it) },
        )

        calls.forEach { (what, call) ->
            val outcome = single(call)
            assertEquals(what, ExceptionsErrorCode.NOT_PERMISSION, (outcome as? Outcome.Error)?.code)
        }
        assertEquals(emptyList<String>(), recorder.calls)

        assertTrue(single { books.deleteContact(ALICE, book, contact, it) } is Outcome.Result)
        assertTrue(single { wallet.getTicketArtifact(ALICE, artifact, it) } is Outcome.Result)
        assertTrue(single { books.getContactPhoto(ALICE, GRANTED_FILE, it) } is Outcome.Result)
    }

    @Test
    fun `an app does not get a contact in a place that its grant does not cover`() {
        val inTheBook = SolidContact(contact, data = data)
        val otherSpelling = SolidContact("http://ALICE.pod/datamodule/contacts/b1/Person/p%32/index.ttl#this", data = data)
        val granted = SolidContact(GRANTED_FILE, data = data)
        val secret = SolidContact(SECRET, data = data)
        val rules = SolidContact("$contactContainer.acl", data = data)
        val moduleRoots = FakeModuleRoots(mapOf(DataModuleId.CONTACTS to listOf(bookContainer)))
        val grants = InMemoryGrantStore(
            listOf(
                grant(
                    entry(GrantTarget.Module(DataModuleId.CONTACTS), AccessLevel.VIEW),
                    entry(GrantTarget.Resource(GRANTED_FILE), AccessLevel.VIEW),
                ),
            ),
        )
        val guarded = AccessGuard(session, ScopedAccessPolicy(grants, moduleRoots)) { CALLER }

        fun answers(found: SolidContact): Pair<List<SolidContact>, ContactMatch> {
            val module = contactsModule(listOf(inTheBook, otherSpelling, secret, rules, granted), ContactMatch(found, book))
            val books = DataModulesBinder(module, ticketsModule, guarded, moduleRoots, scope, Dispatchers.Default)
                .contactsDataModuleInterface
            val list = single { books.listContacts(ALICE, book, it) } as Outcome.Result
            val match = single { books.findContactByWebId(ALICE, "https://bob.pod/profile/card#me", it) } as Outcome.Result
            return list.bundle.parcelable(SolidContactList::class.java)!!.contacts to
                match.bundle.parcelable(ContactMatch::class.java)!!
        }

        val listed = listOf(inTheBook, otherSpelling, granted)
        listed.forEach { assertEquals(listed to ContactMatch(it, book), answers(found = it)) }
        listOf(secret, rules).forEach { assertEquals(listed to ContactMatch(), answers(found = it)) }
    }

    @Test
    fun `an app with Edit on a module cannot name the access rules of the module`() {
        val moduleRoots = FakeModuleRoots(mapOf(DataModuleId.CONTACTS to listOf(bookContainer), DataModuleId.TICKETS to listOf(ticketContainer)))
        val grants = InMemoryGrantStore(
            listOf(
                grant(
                    entry(GrantTarget.Module(DataModuleId.CONTACTS), AccessLevel.EDIT),
                    entry(GrantTarget.Module(DataModuleId.TICKETS), AccessLevel.EDIT),
                ),
            ),
        )
        val guarded = AccessGuard(session, ScopedAccessPolicy(grants, moduleRoots)) { CALLER }
        val scoped = DataModulesBinder(contactsModule, ticketsModule, guarded, moduleRoots, scope, Dispatchers.Default)
        val books = scoped.contactsDataModuleInterface
        val wallet = scoped.ticketsDataModuleInterface
        val calls = mapOf<String, (CapturingCallback) -> Unit>(
            "read" to { books.getContactPhoto(ALICE, "$contactContainer.acl", it) },
            "delete as a contact" to { books.deleteContact(ALICE, book, "$contactContainer.acl", it) },
            "delete as a ticket" to { wallet.deleteTicket(ALICE, "$ticketContainer.acl", it) },
            "write as a ticket" to { wallet.updateTicket(ALICE, "$ticketContainer?ext=acr", NewTicket(title = "Concert"), it) },
            "add to them" to { books.createContact(ALICE, book, data, mutableListOf("$groupContainer.acl"), it) },
        )

        calls.forEach { (what, call) ->
            assertEquals(what, ExceptionsErrorCode.NOT_PERMISSION, (single(call) as? Outcome.Error)?.code)
        }
        assertEquals(emptyList<String>(), recorder.calls)
    }

    @Test
    fun `a pod that does not answer gives its own error and not a refusal`() {
        val unreachable = object : ModuleRootResolver {
            override suspend fun rootContainers(moduleId: String, webId: String): List<String> =
                throw SolidError.fromHttp(503, "The pod is down.").asException()
        }
        val grants = InMemoryGrantStore(listOf(grant(entry(GrantTarget.Module(DataModuleId.CONTACTS), AccessLevel.VIEW))))
        val guarded = AccessGuard(session, ScopedAccessPolicy(grants, unreachable)) { CALLER }
        val scoped = DataModulesBinder(contactsModule, ticketsModule, guarded, unreachable, scope, Dispatchers.Default)

        val outcome = single { scoped.contactsDataModuleInterface.getContact(ALICE, contact, it) }

        assertEquals(Outcome.Error(503, "The pod is down."), outcome)
        assertEquals(emptyList<String>(), recorder.calls)
    }

    @Test
    fun `verbs that can add a container tell the resolver to forget the account`() {
        single { contacts.ensureAddressBookContainer(ALICE, null, null, it) }
        single { contacts.createAddressBook(ALICE, "Friends", true, null, null, it) }
        single { contacts.ensureDefaultAddressBook(ALICE, null, "Contacts", it) }
        single { tickets.createTicket(ALICE, NewTicket(title = "Concert"), null, null, null, null, true, null, it) }
        single { contacts.listAddressBooks(ALICE, it) }
        single { tickets.updateTicket(ALICE, ticket, NewTicket(title = "Concert"), it) }

        assertEquals(listOf(ALICE, ALICE, ALICE, ALICE), roots.invalidated)
    }
}

private const val SECRET = "https://alice.pod/private/secret.ttl"
private const val GRANTED_FILE = "https://alice.pod/pictures/one.jpg"
