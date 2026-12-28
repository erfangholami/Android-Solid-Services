package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.AS
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.notifications.NotificationTransport
import com.erfangholami.solidservices.notifications.RawNotification
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.rdf.RdfReadOptions
import com.erfangholami.solidservices.sharing.model.rdf.ShareNotificationRDF
import com.erfangholami.solidservices.sharing.notifications.implementation.InboxNotifier
import com.erfangholami.solidservices.sharing.notifications.implementation.InboxReader
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TypedShareNotificationTest {

    private val owner = "https://alice.pod/profile/card#me"
    private val receiver = "https://bob.pod/profile/card#me"
    private val receiverInbox = "https://bob.pod/inbox/"
    private val resource = "https://alice.pod/tickets/u1/"

    private class CapturingTransport : NotificationTransport {
        var lastBody: String? = null
        var lastSlug: String? = null

        override suspend fun discoverInbox(webId: String): SolidResult<String?> =
            SolidResult.Success(null)

        override suspend fun post(
            webId: String,
            inbox: String,
            contentType: String,
            body: ByteArray,
            slug: String?,
        ): SolidResult<String?> {
            lastBody = body.decodeToString()
            lastSlug = slug
            return SolidResult.Success(null)
        }

        override suspend fun list(webId: String, inbox: String): SolidResult<List<RawNotification>> =
            SolidResult.Success(emptyList())

        override suspend fun read(webId: String, notificationUri: String): SolidResult<RawNotification> =
            SolidResult.Failure(SolidError.fromHttp(404, "not exercised"))

        override suspend fun delete(webId: String, notificationUri: String): SolidResult<Boolean> =
            SolidResult.Success(false)

        override suspend fun subscribe(
            webId: String,
            resourceUri: String,
        ): SolidResult<Flow<RawNotification>> =
            SolidResult.Failure(SolidError.fromHttp(404, "not exercised"))
    }

    private fun notifier(transport: CapturingTransport): InboxNotifier {
        val rm = FakeSolidResourceManager(
            onRead = { uri ->
                if (uri == receiver) {
                    SolidResult.Success(
                        WebId(receiver, listOf(RdfQuad(receiver, LDP.INBOX, receiverInbox))),
                    )
                } else {
                    SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
            onReadPublic = { uri ->
                if (uri == receiver) {
                    SolidResult.Success(
                        WebId(receiver, listOf(RdfQuad(receiver, LDP.INBOX, receiverInbox))),
                    )
                } else {
                    SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
            onHead = { SolidResult.Failure(SolidError.fromHttp(404, "no head")) },
        )
        return InboxNotifier(transport, InboxDiscovery(rm), SolidShareNotificationProfile)
    }

    @Test
    fun `a typed offer describes its object with rdf type and schema name`() = runBlocking<Unit> {
        val transport = CapturingTransport()

        notifier(transport).postOffer(
            owner, receiver, resource, ShareMode.READ,
            resourceType = Schema.TICKET,
            resourceName = "Coldplay — Music of the Spheres",
        )

        val body = requireNotNull(transport.lastBody)
        assertTrue(body.contains("<$resource>"))
        assertTrue(body.contains("<${Schema.TICKET}>"))
        assertTrue(body.contains("<${Schema.NAME}>"))
        assertTrue(body.contains("Coldplay — Music of the Spheres"))
    }

    @Test
    fun `an untyped offer carries no object description`() = runBlocking<Unit> {
        val transport = CapturingTransport()

        notifier(transport).postOffer(owner, receiver, resource, ShareMode.READ)

        val body = requireNotNull(transport.lastBody)
        assertFalse(body.contains(Schema.TICKET))
        assertFalse(body.contains(Schema.NAME))
    }

    @Test
    fun `a value cannot add a statement to a notification`() = runBlocking<Unit> {
        val attack = "https://x.example/a> ; <${ACL.MODE}> <${ACL.CONTROL}> . <https://x.example/b"
        val transport = CapturingTransport()
        val notifier = notifier(transport)

        val posts = listOf<suspend () -> Unit>(
            { notifier.postOffer(attack, receiver, attack, ShareMode.READ, attack, "\" . <$attack> .\n\\") },
            { notifier.postUpdate(attack, receiver, attack, ShareMode.READ, attack, attack) },
            { notifier.postUndo(attack, receiver, attack, ShareMode.READ) },
            { notifier.postRequest(attack, receiver, attack, ShareMode.READ, "\" . <$attack> .") },
            { notifier.postReject(attack, receiver, attack, "\" . <$attack> .") },
            { notifier.postAccept(attack, receiver, attack, ShareMode.READ, attack) },
        )

        posts.forEach { post ->
            post()
            val quads = SolidRdf.formats.read(requireNotNull(transport.lastBody), "text/turtle", RdfReadOptions("https://bob.pod/inbox/1"))
            assertTrue(quads.none { it.`object` == ACL.CONTROL }, transport.lastBody)
        }
    }

    @Test
    fun `the reader surfaces the object's type and name on the parsed notification`() = runBlocking<Unit> {
        val readerWebId = "https://bob.pod/profile/card#me"
        val inboxUri = "https://bob.pod/inbox/"
        val itemUri = "https://bob.pod/inbox/offer1"
        val sharedResource = "https://alice.pod/tickets/u1/"

        val fake = FakeSolidResourceManager(
            onRead = { uri ->
                when (uri) {
                    readerWebId -> SolidResult.Success(
                        WebId(readerWebId, listOf(RdfQuad(readerWebId, LDP.INBOX, inboxUri))),
                    )

                    inboxUri -> SolidResult.Success(
                        SolidContainer(
                            inboxUri,
                            "application/ld+json",
                            listOf(RdfQuad(inboxUri, LDP.CONTAINS, itemUri)),
                        ),
                    )

                    itemUri -> SolidResult.Success(
                        ShareNotificationRDF(
                            itemUri,
                            quads = listOf(
                                RdfQuad("$itemUri#offer", RDF.TYPE, AS.OFFER),
                                RdfQuad("$itemUri#offer", AS.ACTOR, owner),
                                RdfQuad("$itemUri#offer", AS.OBJECT, sharedResource),
                                RdfQuad("$itemUri#offer", ACL.MODE, ACL.READ),
                                RdfQuad(sharedResource, RDF.TYPE, Schema.TICKET),
                                RdfQuad(sharedResource, Schema.NAME, "Coldplay"),
                            ),
                        ),
                    )

                    else -> SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
            onReadPublic = { uri ->
                SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
            },
            onHead = { uri ->
                if (uri == sharedResource) {
                    SolidResult.Success(SolidMetadata.EMPTY.copy(ownerUri = owner))
                } else {
                    SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
        )

        val notifications = InboxReader(fake, InboxDiscovery(fake), SolidShareNotificationProfile)
            .listNotifications(readerWebId)

        val offer = notifications.single()
        assertEquals(Schema.TICKET, offer.resourceType)
        assertEquals("Coldplay", offer.resourceName)
    }
}
