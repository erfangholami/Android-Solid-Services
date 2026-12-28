package com.erfangholami.solidservices.auth.live

import com.erfangholami.solidservices.auth.SolidAccounts
import com.erfangholami.solidservices.auth.implementation.JwsAlgorithm
import com.erfangholami.solidservices.contacts.SolidContactsDataModule
import com.erfangholami.solidservices.contacts.model.PhoneType
import com.erfangholami.solidservices.contacts.model.contactData
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.io.asInputStream
import com.erfangholami.solidservices.core.io.readBytes
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidNonRDFResource
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.encodeIri
import com.erfangholami.solidservices.core.vocab.DC
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.core.vocab.XSD
import com.erfangholami.solidservices.http.implementation.FreshReads
import com.erfangholami.solidservices.notifications.NotificationTransport
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.readProfile
import com.erfangholami.solidservices.sharing.SharingManager
import com.erfangholami.solidservices.sharing.model.CatalogEntry
import com.erfangholami.solidservices.sharing.model.ShareNotificationType
import com.erfangholami.solidservices.sharing.notifications.NotificationsManager
import com.erfangholami.solidservices.tickets.SolidTicketsDataModule
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.TicketBarcode
import com.erfangholami.solidservices.tickets.model.TicketCategory
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/**
 * Runs the library against a real Solid server, with real accounts, tokens and access rules.
 *
 * A normal test run skips this class. `docs/project/contributing.md` tells how to start a server and
 * how to name it: `-DsolidServers=http://localhost:3055/`.
 */
class SolidServerTest {

    /** Two people with their pods on the server at [url]. */
    private class Scene(
        val url: String,
        val accounts: SolidAccounts,
        val resources: SolidResourceManager,
        val alice: Person,
        val bob: Person,
    ) {
        suspend fun Person.put(name: String, type: String, body: String): String =
            "$storage$name".also { resources.putRaw(webId, it, type, body.encodeToByteArray()).getOrThrow() }

        suspend fun Person.read(uri: String): SolidRDFResource =
            resources.read(webId, uri, resourceClass<SolidRDFResource>()).getOrThrow()

        suspend fun Person.typeOf(uri: String): String? =
            resources.read(webId, uri, resourceClass<SolidNonRDFResource>()).getOrThrow().getContentType().substringBefore(';')

        suspend fun Person.codeOfReading(uri: String): SolidErrorCode? = withContext(FreshReads) {
            (resources.read(webId, uri, resourceClass<SolidRDFResource>()) as? SolidResult.Failure)?.error?.code
        }

        suspend fun Person.codeOfWriting(uri: String): SolidErrorCode? {
            val patch = N3Patch.build { insertLiteral(encodeIri(uri), DC.TITLE, Uuid.random().toString()) }
            return (resources.patch(webId, uri, patch) as? SolidResult.Failure)?.error?.code
        }
    }

    private fun onEachServer(test: suspend Scene.() -> Unit) = runBlocking<Unit> {
        val servers = liveServers()
        if (servers.isEmpty()) skipTest("no server is named")
        servers.forEach { url -> sceneAt(url).test() }
    }

    private suspend fun sceneAt(url: String): Scene {
        val server = SolidTestServer(url)
        val resources = SolidResourceManager.getInstance(server.accounts)
        val (alice, bob) = listOf("alice", "bob").map { name ->
            server.person(name).also { person ->
                val link = N3Patch.build { insert(person.webId, PIM.STORAGE, person.storage) }
                resources.patch(person.webId, person.webId, link).getOrThrow()
            }
        }
        return Scene(url, server.accounts, resources, alice, bob)
    }

    private fun List<RdfQuad>.withoutBlankNodes(): Set<RdfQuad> =
        filterNot { it.isBlankSubject || it.isBlankObject }.toSet()

    @Test
    fun `a pod lists what is in it`() = onEachServer {
        val note = alice.put("notes/one.ttl", "text/turtle", "<> <${DC.TITLE}> \"One\" .")

        val storage = resources.read(alice.webId, alice.storage, resourceClass<SolidContainer>()).getOrThrow()
        val notes = resources.listContainer(alice.webId, "${alice.storage}notes/").getOrThrow()

        assertTrue(storage.getContained().map { it.identifier }.containsAll(listOf("${alice.storage}notes/", "${alice.storage}profile/")))
        assertEquals(listOf(note), notes.map { it.identifier })
    }

    @Test
    fun `everybody reads a profile and its storage is the pod`() = onEachServer {
        val profile = resources.readPublic(alice.webId, resourceClass<WebId>()).getOrThrow()

        assertEquals(listOf(alice.storage), profile.getStorages())
        assertEquals(listOf(url), profile.getOidcIssuers())
    }

    @Test
    fun `new tokens open the pod like the first ones`() = onEachServer {
        val note = alice.put("note.ttl", "text/turtle", "<> <${DC.TITLE}> \"Mine\" .")
        val before = accounts.authHeaders(alice.webId, "GET", note).getValue("Authorization")

        assertTrue(accounts.hasValidToken(alice.webId, forceRefresh = true))

        assertNotEquals(before, accounts.authHeaders(alice.webId, "GET", note).getValue("Authorization"))
        assertEquals("Mine", alice.read(note).getAllQuads().single().`object`)
        assertEquals(setOf(alice.webId, bob.webId), accounts.getAllLoggedInProfiles().map { it.userInfo?.webId }.toSet())
    }

    @Test
    fun `a key of each type that the server knows opens the pod`() = onEachServer {
        JwsAlgorithm.entries.filter { it.kind != JwsAlgorithm.Kind.RSA_PSS }.forEach { type ->
            val server = SolidTestServer(url, keyType = type)
            val carol = server.person("carol")
            val access = SolidResourceManager.getInstance(server.accounts)

            access.putRaw(carol.webId, "${carol.storage}note.txt", "text/plain", "Mine".encodeToByteArray()).getOrThrow()

            assertTrue(server.accounts.hasValidToken(carol.webId, forceRefresh = true), type.name)
            assertTrue(access.exists(carol.webId, "${carol.storage}note.txt").getOrThrow(), type.name)
        }
    }

    @Test
    fun `a user can sign out at the provider`() = onEachServer {
        val server = SolidTestServer(url)

        assertTrue(server.signOut(server.person("dave")))
    }

    @Test
    fun `a name can have each character`() = onEachServer {
        listOf("café.ttl", "a b (c).ttl", "100%25.ttl", "Übersicht/Größe.ttl", "日本.ttl", "😀.ttl", "a+b&c=d.ttl", "x'y.ttl").forEach { name ->
            val uri = alice.put(name, "text/turtle", "<> <${DC.TITLE}> \"Found\" .")

            assertEquals(listOf("Found"), alice.read(uri).getAllQuads().map { it.`object` }, name)
            assertEquals(null, alice.codeOfWriting(uri), name)
            resources.delete(alice.webId, uri).getOrThrow()
            assertEquals(SolidErrorCode.NOT_FOUND, alice.codeOfReading(uri), name)
        }
    }

    @Test
    fun `a graph is the same after a journey in each syntax`() = onEachServer {
        val subject = "${alice.storage}thing#it"
        val graph = listOf(
            RdfQuad(subject, DC.TITLE, "Grüße \"quoted\" \\ and\na new line 😀", XSD.STRING, "de"),
            RdfQuad(subject, DC.TITLE, "plain", XSD.STRING),
            RdfQuad(subject, "https://example.org/count", "0042", "http://www.w3.org/2001/XMLSchema#integer"),
            RdfQuad(subject, "https://example.org/see", "https://example.org/a?b=c&d=%20e#f"),
            RdfQuad(subject, "https://example.org/part", "_:b0"),
            RdfQuad("_:b0", "https://example.org/size", "1.5", "http://www.w3.org/2001/XMLSchema#decimal"),
        )

        listOf("text/turtle", "application/ld+json", "application/n-triples", "application/n-quads").forEach { type ->
            val uri = alice.put("graph-${type.substringAfter('/').filter { it.isLetter() }}", type, SolidRdf.formats.write(graph, type))
            val answer = alice.read(uri).getAllQuads()

            assertEquals(graph.withoutBlankNodes(), answer.withoutBlankNodes(), type)
            val part = answer.single { it.predicate == "https://example.org/part" }.`object`
            assertEquals("1.5", answer.single { it.subject == part }.`object`, type)
            assertEquals(graph.size, answer.size, type)
        }
    }

    @Test
    fun `an edit keeps the syntax of the file`() = onEachServer {
        listOf("text/turtle", "application/ld+json").forEach { type ->
            val subject = "${alice.storage}edited#it"
            val before = SolidRdf.formats.write(listOf(RdfQuad(subject, DC.TITLE, "Before", XSD.STRING)), type)
            val uri = alice.put("edited-${type.length}", type, before)

            val document = alice.read(uri)
            document.addQuadLiteral(subject, DC.TITLE, "After")
            resources.update(alice.webId, document).getOrThrow()

            assertEquals(listOf("After"), alice.read(uri).getAllQuads().map { it.`object` })
            if (type == "text/turtle") assertEquals(type, alice.typeOf(uri))
        }
    }

    @Test
    fun `a patch changes only its own statement`() = onEachServer {
        val uri = alice.put("patched.ttl", "text/turtle", "<> <${DC.TITLE}> \"Old\"; <${DC.DESCRIPTION}> \"Stays\" .")
        val before = alice.read(uri)
        val after = alice.read(uri).apply { addQuadLiteral(uri, DC.TITLE, "New \"title\"") }

        resources.patch(alice.webId, uri, N3Patch.fromDiff(before, after)).getOrThrow()

        assertEquals(setOf("New \"title\"", "Stays"), alice.read(uri).getAllQuads().map { it.`object` }.toSet())
    }

    @Test
    fun `a binary file keeps its bytes and its type`() = onEachServer {
        val bytes = ByteArray(300_000) { (it * 31).toByte() }
        val uri = "${alice.storage}photo.png"

        resources.writeStream(alice.webId, uri, "image/png", bytes.size.toLong()) { bytes.asInputStream() }.getOrThrow()

        val stream = resources.readStream(alice.webId, uri).getOrThrow()
        assertContentEquals(bytes, stream.use { it.stream().readBytes() })
        assertEquals("image/png", stream.contentType)
    }

    @Test
    fun `a share opens a document for one person and a revoke closes it`() = onEachServer {
        val sharing = SharingManager.getInstance(resources)
        val inbox = NotificationsManager.getInstance(resources)
        inbox.ensureInbox(bob.webId).getOrThrow()
        val note = alice.put("shared.ttl", "text/turtle", "<> <${DC.TITLE}> \"Shared\" .")
        val receiver = ShareReceiver.WebIdReceiver(bob.webId)
        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfReading(note))

        sharing.createShare(alice.webId, note, ShareMode.READ, receiver).getOrThrow()
        assertEquals(null, bob.codeOfReading(note))
        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfWriting(note))
        assertEquals(null, alice.codeOfWriting(note))
        assertEquals(listOf(ShareMode.READ), sharing.getGivenSharesForResource(alice.webId, note).getOrThrow().map { it.mode })

        val offers = inbox.listNotifications(bob.webId).getOrThrow()
        assertEquals(listOf(note), offers.filter { it.type == ShareNotificationType.OFFER }.map { it.resourceUri })
        assertEquals(listOf(note), sharing.syncReceivedShares(bob.webId, offers).getOrThrow().map { it.resourceUri })

        sharing.updateShare(alice.webId, note, ShareMode.WRITE, receiver).getOrThrow()
        assertEquals(null, bob.codeOfWriting(note))

        sharing.revokeShare(alice.webId, note, receiver).getOrThrow()
        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfReading(note))
        assertEquals(null, alice.codeOfWriting(note))
        assertEquals(emptyList(), sharing.getStoredGivenShares(alice.webId).getOrThrow().map { it.resourceUri })
    }

    @Test
    fun `a shared folder opens what is in it and nothing else`() = onEachServer {
        val sharing = SharingManager.getInstance(resources)
        val inside = alice.put("album/one.ttl", "text/turtle", "<> <${DC.TITLE}> \"Inside\" .")
        val outside = alice.put("private/two.ttl", "text/turtle", "<> <${DC.TITLE}> \"Outside\" .")

        sharing.createShare(
            alice.webId, "${alice.storage}album/", ShareMode.READ, ShareReceiver.WebIdReceiver(bob.webId), notifyReceiver = false,
        ).getOrThrow()

        assertEquals(null, bob.codeOfReading(inside))
        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfReading(outside))
        val later = alice.put("album/later.ttl", "text/turtle", "<> <${DC.TITLE}> \"Later\" .")
        assertEquals(null, bob.codeOfReading(later))
    }

    @Test
    fun `a rule of a different app for two people ends for one of them`() = onEachServer {
        val server = SolidTestServer(url)
        val carol = server.person("carol")
        val carolsAccess = SolidResourceManager.getInstance(server.accounts)
        suspend fun carolReads(uri: String) = withContext(FreshReads) {
            carolsAccess.read(carol.webId, uri, resourceClass<SolidRDFResource>()).getOrNull() != null
        }

        val sharing = SharingManager.getInstance(resources)
        val note = alice.put("team.ttl", "text/turtle", "<> <${DC.TITLE}> \"Team\" .")
        val rules = resources.head(alice.webId, note).getOrThrow().aclUri!!
        val document = if (rules.endsWith(".acr")) {
            """
            <#root> a acp:AccessControlResource ; acp:resource <$note> ; acp:accessControl <#rules> .
            <#rules> a acp:AccessControl ; acp:apply <#owner>, <#team> .
            <#owner> a acp:Policy ; acp:allow acl:Read, acl:Write, acl:Control ; acp:anyOf [ a acp:Matcher ; acp:agent <${alice.webId}> ] .
            <#team> a acp:Policy ; acp:allow acl:Read ; acp:anyOf [ a acp:Matcher ; acp:agent <${bob.webId}>, <${carol.webId}> ] .
            """
        } else {
            """
            <#owner> a acl:Authorization ; acl:accessTo <$note> ; acl:agent <${alice.webId}> ; acl:mode acl:Read, acl:Write, acl:Control .
            <#team> a acl:Authorization ; acl:accessTo <$note> ; acl:agent <${bob.webId}>, <${carol.webId}> ; acl:mode acl:Read .
            """
        }
        val prefixes = "@prefix acl: <http://www.w3.org/ns/auth/acl#> .\n@prefix acp: <http://www.w3.org/ns/solid/acp#> .\n"
        resources.putRaw(alice.webId, rules, "text/turtle", (prefixes + document.trimIndent()).encodeToByteArray()).getOrThrow()
        assertEquals(null, bob.codeOfReading(note))
        assertTrue(carolReads(note))
        assertEquals(
            setOf(bob.webId, carol.webId),
            sharing.getGivenSharesForResource(alice.webId, note).getOrThrow().map { (it.receiver as ShareReceiver.WebIdReceiver).webId }.toSet(),
        )

        sharing.revokeShare(alice.webId, note, ShareReceiver.WebIdReceiver(bob.webId)).getOrThrow()

        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfReading(note))
        assertTrue(carolReads(note))

        sharing.createShare(alice.webId, note, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob.webId), notifyReceiver = false).getOrThrow()

        assertEquals(null, bob.codeOfWriting(note))
        assertTrue(carolReads(note))

        sharing.makePrivate(alice.webId, note).getOrThrow()

        assertEquals(SolidErrorCode.FORBIDDEN, bob.codeOfReading(note))
        assertEquals(false, carolReads(note))
        assertEquals(null, alice.codeOfWriting(note))
    }

    @Test
    fun `a person on a different device reads the catalog of the owner`() = onEachServer {
        val server = SolidTestServer(url)
        val carol = server.person("carol")
        val carolsSharing = SharingManager.getInstance(SolidResourceManager.getInstance(server.accounts))
        val sharing = SharingManager.getInstance(resources)
        val trip = CatalogEntry("${alice.storage}trip.ttl", "Trip", null, null)
        val notes = CatalogEntry("${alice.storage}notes.ttl", "Notes", null, null)
        suspend fun carolSees() = withContext(FreshReads) { carolsSharing.getOwnerCatalog(carol.webId, alice.webId).getOrThrow() }
        assertEquals(emptyList(), carolSees())

        sharing.publishCatalogEntry(alice.webId, trip).getOrThrow()
        sharing.publishCatalogEntry(alice.webId, notes).getOrThrow()
        assertEquals(setOf(trip, notes), carolSees().toSet())

        sharing.removeCatalogEntry(alice.webId, trip.resourceUri).getOrThrow()
        assertEquals(listOf(notes), carolSees())

        val ownPage = CatalogEntry("${carol.storage}page.ttl", "Page", null, null)
        carolsSharing.publishCatalogEntry(carol.webId, ownPage).getOrThrow()
        val profile = resources.readProfile(carol.webId).getOrThrow()
        assertEquals(emptyList(), profile.getStorages(), "carol's profile does not name her storage")
        assertEquals(listOf(ownPage), sharing.getOwnerCatalog(alice.webId, carol.webId).getOrThrow())
    }

    @Test
    fun `a contact comes back with every field`() = onEachServer {
        val module = SolidContactsDataModule.getInstance(resources)
        val contacts = module.contacts
        val book = module.books.create(alice.webId, "Friends", storage = alice.storage).getOrThrow()
        val data = contactData {
            fullName = "Zoë \"Zed\" O'Neil"
            nickname = "Zed"
            birthday = "1990-02-28"
            note = "First line\nSecond line"
            phone("+31612345678", PhoneType.CELL)
            email("zoe@example.org")
        }

        val created = contacts.create(alice.webId, book.uri, data).getOrThrow()
        val updated = contacts.update(alice.webId, book.uri, created.uri, created.data.copy(nickname = "Z")).getOrThrow()
        val stored = contacts.get(alice.webId, created.uri).getOrThrow().data

        assertEquals("Z", updated.data.nickname)
        assertEquals(data.copy(nickname = "Z", uid = stored.uid, name = stored.name), stored)
        assertEquals(listOf(created.uri), contacts.list(alice.webId, book.uri).getOrThrow().contacts.map { it.uri })
        contacts.delete(alice.webId, book.uri, created.uri).getOrThrow()
        assertEquals(emptyList(), contacts.list(alice.webId, book.uri).getOrThrow().contacts.map { it.uri })
    }

    @Test
    fun `an address book is found when only the preferences file names the type index`() = onEachServer {
        val books = SolidContactsDataModule.getInstance(resources).books
        val book = "${alice.storage}contacts/index.ttl#this"
        val index = alice.put(
            "settings/privateTypeIndex.ttl", "text/turtle",
            """
            @prefix solid: <http://www.w3.org/ns/solid/terms#> .
            @prefix vcard: <http://www.w3.org/2006/vcard/ns#> .
            <> a solid:TypeIndex, solid:UnlistedDocument .
            <#book> a solid:TypeRegistration ; solid:forClass vcard:AddressBook ; solid:instance <$book> .
            """.trimIndent(),
        )
        val preferences = alice.put("settings/prefs.ttl", "text/turtle", "<${alice.webId}> <${Solid.PRIVATE_TYPE_INDEX}> <$index> .")
        val link = N3Patch.build { insert(alice.webId, PIM.PREFERENCES_FILE, preferences) }
        resources.patch(alice.webId, alice.webId, link).getOrThrow()

        assertEquals(listOf(book), books.list(alice.webId).getOrThrow().privateAddressBookUris)
        val second = books.create(alice.webId, "Friends").getOrThrow()
        assertEquals(setOf(book, second.uri), books.list(alice.webId).getOrThrow().privateAddressBookUris.toSet())
        assertEquals(null, resources.readProfile(alice.webId).getOrThrow().getPrivateTypeIndex(), "the profile stays as it is")
    }

    @Test
    fun `a ticket comes back with its barcode and its original file`() = onEachServer {
        val tickets = SolidTicketsDataModule.getInstance(resources).tickets
        val ticket = NewTicket(
            title = "Concert — Überraschung",
            category = TicketCategory.EVENT,
            validFrom = "2026-12-31T20:00:00Z",
            barcodes = listOf(TicketBarcode(payload = "M1 \"A\\B\" 0042")),
        )

        val created = tickets.create(
            alice.webId, ticket, storage = alice.storage,
            artifact = byteArrayOf(1, 2, 3), artifactContentType = "application/vnd.apple.pkpass",
        ).getOrThrow()
        val stored = tickets.get(alice.webId, created.uri).getOrThrow()

        assertEquals(listOf(ticket.title, ticket.category, ticket.validFrom), listOf(stored.title, stored.category, stored.validFrom))
        assertEquals(ticket.barcodes.map { it.payload }, stored.barcodes.map { it.payload })
        assertContentEquals(byteArrayOf(1, 2, 3), tickets.getArtifact(alice.webId, stored.artifactUri!!).getOrThrow().bytes)
        assertEquals(listOf(created.uri), tickets.list(alice.webId).getOrThrow().tickets.map { it.uri })
        tickets.delete(alice.webId, created.uri).getOrThrow()
        assertEquals(emptyList(), tickets.list(alice.webId).getOrThrow().tickets.map { it.uri })
    }

    @Test
    fun `a change of a document arrives as a notification`() = onEachServer {
        val note = alice.put("watched.ttl", "text/turtle", "<> <${DC.TITLE}> \"One\" .")
        val changes = NotificationTransport.getInstance(accounts).subscribe(alice.webId, note).getOrThrow()

        runBlocking {
            val first = async { withTimeout(15_000) { changes.first() } }
            delay(1_000)
            alice.put("watched.ttl", "text/turtle", "<> <${DC.TITLE}> \"Two\" .")

            assertEquals(note, first.await().`object`)
        }
    }
}
