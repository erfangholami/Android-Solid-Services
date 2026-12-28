package com.erfangholami.solidservices.tickets

import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.InMemoryPodResourceManager
import com.erfangholami.solidservices.testing.inMemoryPod
import com.erfangholami.solidservices.tickets.implementation.SolidTicketsDataModuleHelper
import com.erfangholami.solidservices.tickets.implementation.TicketEngine
import com.erfangholami.solidservices.tickets.model.NewTicket
import com.erfangholami.solidservices.tickets.model.NewTicketImages
import com.erfangholami.solidservices.tickets.model.Ticket
import com.erfangholami.solidservices.tickets.model.TicketCategory
import com.erfangholami.solidservices.tickets.model.TicketImages
import com.erfangholami.solidservices.tickets.model.rdf.TicketRDF
import com.erfangholami.solidservices.tickets.model.rdf.TicketsIndexRDF
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TicketEngineTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val storage = "https://alice.pod/"
    private val ticketsContainer = "https://alice.pod/datamodule/tickets/"
    private val indexUri = "${ticketsContainer}index"
    private val privateIndexUri = "https://alice.pod/settings/privateTypeIndex"
    private val publicIndexUri = "https://alice.pod/settings/publicTypeIndex"

    private lateinit var fake: InMemoryPodResourceManager
    private lateinit var engine: TicketEngine

    @BeforeTest
    fun setUp() {
        fake = inMemoryPod(webId, privateIndexUri, publicIndexUri, conflictOnExistingCreate = true)
        engine = TicketEngine(SolidTicketsDataModuleHelper(fake))
    }

    private fun privateIndex() = fake.store[privateIndexUri] as PrivateTypeIndex

    private fun create(newTicket: NewTicket = NewTicket(title = "Concert")) = runBlocking {
        engine.create(webId, newTicket, storage = storage).getOrThrow()
    }

    @Test
    fun `create stores the ticket in its own container with attachments index row and registration`() =
        runBlocking {
            val created = engine.create(
                ownerWebId = webId,
                newTicket = NewTicket(title = "Concert", category = TicketCategory.EVENT),
                storage = storage,
                artifact = byteArrayOf(1, 2, 3),
                artifactContentType = "application/vnd.apple.pkpass",
                images = NewTicketImages(logo = byteArrayOf(4), strip = byteArrayOf(5)),
            ).getOrThrow()

            assertTrue(
                Regex("${Regex.escape(ticketsContainer)}[0-9a-f-]+/ticket#this").matches(created.uri),
                created.uri,
            )
            val ticketDir = created.uri.removeSuffix("ticket#this")

            assertContentEquals(byteArrayOf(1, 2, 3), fake.rawPuts["${ticketDir}artifact.pkpass"])
            assertContentEquals(byteArrayOf(4), fake.rawPuts["${ticketDir}logo.png"])
            assertContentEquals(byteArrayOf(5), fake.rawPuts["${ticketDir}strip.png"])
            assertFalse(fake.rawPuts.containsKey("${ticketDir}icon.png"))
            assertEquals("${ticketDir}artifact.pkpass", created.artifactUri)
            assertEquals(
                TicketImages(logo = "${ticketDir}logo.png", strip = "${ticketDir}strip.png"),
                created.images,
            )

            val index = fake.store[indexUri] as TicketsIndexRDF
            assertEquals(created.uri, index.getTickets().single().uri)
            assertEquals(listOf(indexUri), privateIndex().getInstances(Schema.TICKET))
        }

    @Test
    fun `list discovers tickets through the index instance registration`() = runBlocking<Unit> {
        create()
        val listed = engine.list(webId).getOrThrow()
        assertEquals(listOf("Concert"), listed.tickets.map { it.title })
    }

    @Test
    fun `delete removes the whole per-ticket container and its index row`() = runBlocking<Unit> {
        val created = engine.create(
            ownerWebId = webId,
            newTicket = NewTicket(title = "Concert"),
            storage = storage,
            artifact = byteArrayOf(9),
            artifactContentType = "application/vnd.apple.pkpass",
            images = NewTicketImages(logo = byteArrayOf(7)),
        ).getOrThrow()
        val ticketDir = created.uri.removeSuffix("ticket#this")

        engine.delete(webId, created.uri).getOrThrow()

        assertTrue(fake.deletedUris.contains(ticketDir))
        assertFalse(fake.store.keys.any { it.startsWith(ticketDir) })
        assertTrue((fake.store[indexUri] as TicketsIndexRDF).getTickets().isEmpty())
    }

    @Test
    fun `update refreshes the cached index row`() = runBlocking<Unit> {
        val created = create()
        engine.update(webId, created.uri, NewTicket(title = "Concert (moved)")).getOrThrow()
        val index = fake.store[indexUri] as TicketsIndexRDF
        assertEquals("Concert (moved)", index.getTickets().single().title)
    }

    @Test
    fun `copiedFrom provenance survives the create round trip`() = runBlocking<Unit> {
        val original = "https://bob.pod/tickets/u9/ticket#this"
        val created = create(NewTicket(title = "Copied concert", copiedFrom = original))
        assertEquals(original, created.copiedFrom)
    }

    @Test
    fun `findInContainer resolves the ticket through the conventional document member`() =
        runBlocking {
            val created = create()
            val ticketDir = created.uri.removeSuffix("ticket#this")
            fake.put(
                SolidContainer(
                    ticketDir,
                    "application/ld+json",
                    listOf(
                        RdfQuad(ticketDir, LDP.CONTAINS, "${ticketDir}ticket"),
                        RdfQuad(ticketDir, LDP.CONTAINS, "${ticketDir}artifact.pkpass"),
                    ),
                ),
            )

            val found = engine.findInContainer(webId, ticketDir).getOrThrow()

            assertEquals(created.uri, found.uri)
            assertEquals("Concert", found.title)
        }

    @Test
    fun `findInContainer falls back to member type scanning for unconventional names`() =
        runBlocking {
            val dir = "${ticketsContainer}odd/"
            val doc = "${dir}pass"
            fake.put(
                SolidContainer(
                    dir, "application/ld+json",
                    listOf(RdfQuad(dir, LDP.CONTAINS, doc)),
                ),
            )
            fake.store[doc] = SolidRDFResource(
                doc,
                "application/ld+json",
                listOf(
                    RdfQuad("$doc#this", RDF.TYPE, Schema.TICKET),
                    RdfQuad("$doc#this", Schema.NAME, "Oddly named"),
                ),
                null,
            )

            val found = engine.findInContainer(webId, dir).getOrThrow()

            assertEquals("$doc#this", found.uri)
            assertEquals("Oddly named", found.title)
        }

    @Test
    fun `findInContainer fails with NOT_FOUND when the container holds no ticket`() = runBlocking<Unit> {
        val dir = "${ticketsContainer}empty/"
        fake.put(
            SolidContainer(
                dir, "application/ld+json",
                listOf(RdfQuad(dir, LDP.CONTAINS, "${dir}note.txt")),
            ),
        )

        val result = engine.findInContainer(webId, dir)

        assertEquals(SolidErrorCode.NOT_FOUND, result.errorOrNull()?.code)
    }

    @Test
    fun `the shareable-entity contract maps targets names and the public artifact`() {
        assertEquals(Schema.TICKET, engine.entityTypeIri)
        assertEquals(
            "${ticketsContainer}u1/",
            engine.shareTarget("${ticketsContainer}u1/ticket#this"),
        )

        val ticket = Ticket(
            uri = "${ticketsContainer}u1/ticket#this",
            title = "Concert",
            artifactUri = "${ticketsContainer}u1/artifact.pkpass",
        )
        assertEquals(ticket.artifactUri, engine.publicShareTarget(ticket))
        assertNull(engine.publicShareTarget(ticket.copy(sharingProhibited = true)))
        assertNull(engine.publicShareTarget(ticket.copy(artifactUri = null)))
        assertEquals("Concert", engine.displayName(ticket))
    }

    @Test
    fun `putArtifact rewrites the artifact and provided image roles keeping the rest`() =
        runBlocking {
            val created = engine.create(
                ownerWebId = webId,
                newTicket = NewTicket(title = "Concert"),
                storage = storage,
                artifact = byteArrayOf(1),
                artifactContentType = "application/vnd.apple.pkpass",
                images = NewTicketImages(logo = byteArrayOf(2), strip = byteArrayOf(3)),
            ).getOrThrow()
            val ticketDir = created.uri.removeSuffix("ticket#this")

            val refreshed = engine.putArtifact(
                ownerWebId = webId,
                ticketUri = created.uri,
                artifact = byteArrayOf(9),
                artifactContentType = "application/vnd.apple.pkpass",
                images = NewTicketImages(strip = byteArrayOf(8)),
            ).getOrThrow()

            assertContentEquals(byteArrayOf(9), fake.rawPuts["${ticketDir}artifact.pkpass"])
            assertContentEquals(byteArrayOf(8), fake.rawPuts["${ticketDir}strip.png"])
            assertContentEquals(byteArrayOf(2), fake.rawPuts["${ticketDir}logo.png"])
            assertEquals(
                TicketImages(logo = "${ticketDir}logo.png", strip = "${ticketDir}strip.png"),
                refreshed.images,
            )
            assertEquals("${ticketDir}artifact.pkpass", refreshed.artifactUri)
        }

    @Test
    fun `delete of a ticket beside the index keeps the other tickets`() = runBlocking<Unit> {
        val kept = engine.create(webId, NewTicket(title = "Concert"), storage).getOrThrow()
        val collection = kept.uri.removeSuffix("ticket#this").removeSuffix("/").substringBeforeLast('/') + "/"
        val artifact = "${collection}flat.pdf"
        fake.rawPuts[artifact] = byteArrayOf(1)
        val flat = putBesideIndex(collection, "flat", artifact)

        engine.delete(webId, flat).getOrThrow()

        assertEquals(listOf("${collection}flat", artifact), fake.deletedUris)
        assertEquals(listOf(kept.uri), engine.list(webId).getOrThrow().tickets.map { it.uri })
        assertTrue(kept.uri in fake.store)
    }

    @Test
    fun `putArtifact of a ticket beside the index keeps the files of the other tickets`() = runBlocking<Unit> {
        val own = engine.create(webId, NewTicket(title = "Concert"), storage).getOrThrow()
        val collection = own.uri.removeSuffix("ticket#this").removeSuffix("/").substringBeforeLast('/') + "/"
        val first = putBesideIndex(collection, "first.ttl")
        val second = putBesideIndex(collection, "second.ttl")

        val updated = listOf(first, second).map { ticket ->
            engine.putArtifact(
                ownerWebId = webId,
                ticketUri = ticket,
                artifact = byteArrayOf(9),
                artifactContentType = "application/vnd.apple.pkpass",
                images = NewTicketImages(logo = byteArrayOf(8)),
            ).getOrThrow()
        }

        assertEquals(listOf("${collection}first.pkpass", "${collection}second.pkpass"), updated.map { it.artifactUri })
        assertEquals(updated.map { it.artifactUri }.toSet(), fake.rawPuts.keys.toSet<String?>())
        assertTrue(updated.all { it.images == null })
    }

    @Test
    fun `putArtifact does not write to an address outside the container of the ticket`() = runBlocking<Unit> {
        val outside = "https://alice.pod/private/secret.pdf"
        val created = engine.create(webId, NewTicket(title = "Concert"), storage).getOrThrow()
        (fake.store[created.uri] as TicketRDF).setArtifactUri(outside)

        val refreshed = engine.putArtifact(webId, created.uri, byteArrayOf(9), "application/pdf").getOrThrow()

        val artifact = "${created.uri.removeSuffix("ticket#this")}artifact.pdf"
        assertEquals(artifact, refreshed.artifactUri)
        assertEquals(setOf(artifact), fake.rawPuts.keys)
    }

    private fun putBesideIndex(collection: String, document: String, artifact: String? = null): String {
        val uri = "$collection$document#this"
        fake.put(
            TicketRDF(uri).apply {
                setTitle(document)
                if (artifact != null) setArtifactUri(artifact)
            },
        )
        (fake.store["$collection$TICKETS_INDEX_NAME"] as TicketsIndexRDF).addTicket(fake.store[uri] as TicketRDF)
        return uri
    }
}
