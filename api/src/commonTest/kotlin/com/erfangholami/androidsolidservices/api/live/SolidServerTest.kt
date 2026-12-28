package com.erfangholami.androidsolidservices.api.live

import com.erfangholami.androidsolidservices.api.auth.SolidAccounts
import com.erfangholami.androidsolidservices.api.auth.implementation.JwsAlgorithm
import com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation.AddressBookEngine
import com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation.ContactEngine
import com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation.ContactsPodAccess
import com.erfangholami.androidsolidservices.api.datamodule.contacts.implementation.GroupEngine
import com.erfangholami.androidsolidservices.api.datamodule.tickets.implementation.SolidTicketsDataModuleHelper
import com.erfangholami.androidsolidservices.api.datamodule.tickets.implementation.TicketEngine
import com.erfangholami.androidsolidservices.api.notifications.NotificationsManager
import com.erfangholami.androidsolidservices.api.notifications.implementation.NotificationTransportImplementation
import com.erfangholami.androidsolidservices.api.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.implementation.SolidResourceManagerImplementation
import com.erfangholami.androidsolidservices.api.sharing.implementation.SharingManagerHelper
import com.erfangholami.androidsolidservices.api.sharing.implementation.SharingManagerImplementation
import com.erfangholami.androidsolidservices.shared.io.asInputStream
import com.erfangholami.androidsolidservices.shared.io.readBytes
import com.erfangholami.androidsolidservices.shared.model.contacts.PhoneType
import com.erfangholami.androidsolidservices.shared.model.contacts.contactData
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidNonRDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.model.resource.resourceClass
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotificationType
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver
import com.erfangholami.androidsolidservices.shared.model.tickets.NewTicket
import com.erfangholami.androidsolidservices.shared.model.tickets.TicketBarcode
import com.erfangholami.androidsolidservices.shared.model.tickets.TicketCategory
import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf
import com.erfangholami.androidsolidservices.shared.rdf.patch.N3Patch
import com.erfangholami.androidsolidservices.shared.result.SolidErrorCode
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.util.encodeIri
import com.erfangholami.androidsolidservices.shared.vocab.DC
import com.erfangholami.androidsolidservices.shared.vocab.PIM
import com.erfangholami.androidsolidservices.shared.vocab.XSD
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

        suspend fun Person.codeOfReading(uri: String): SolidErrorCode? =
            (resources.read(webId, uri, resourceClass<SolidRDFResource>()) as? SolidResult.Failure)?.error?.code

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
        SharingManagerImplementation.resetForTest()
        SharingManagerHelper.resetForTest()
        NotificationsManagerImplementation.resetForTest()
        SolidTicketsDataModuleHelper.resetForTest()
        val server = SolidTestServer(url)
        val resources = SolidResourceManagerImplementation(server.accounts)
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
            val access = SolidResourceManagerImplementation(server.accounts)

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
        val sharing = SharingManagerImplementation.getInstance(resources)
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
        val sharing = SharingManagerImplementation.getInstance(resources)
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
    fun `a contact comes back with every field`() = onEachServer {
        val pod = ContactsPodAccess(resources)
        val contacts = ContactEngine(pod, GroupEngine(pod))
        val book = AddressBookEngine(pod).create(alice.webId, "Friends", storage = alice.storage).getOrThrow()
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
    fun `a ticket comes back with its barcode and its original file`() = onEachServer {
        val tickets = TicketEngine(SolidTicketsDataModuleHelper.getInstance(resources))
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
        val changes = NotificationTransportImplementation.create(resources, auth = accounts).subscribe(alice.webId, note).getOrThrow()

        runBlocking {
            val first = async { withTimeout(15_000) { changes.first() } }
            delay(1_000)
            alice.put("watched.ttl", "text/turtle", "<> <${DC.TITLE}> \"Two\" .")

            assertEquals(note, first.await().`object`)
        }
    }
}
