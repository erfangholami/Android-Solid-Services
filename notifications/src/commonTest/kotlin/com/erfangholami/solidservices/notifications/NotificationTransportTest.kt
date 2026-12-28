package com.erfangholami.solidservices.notifications

import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.Notify
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.notifications.implementation.NotificationTransportImplementation
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationTransportTest {

    private val fakeAuth = object : SolidSession {
        override suspend fun hasValidToken(webId: String, forceRefresh: Boolean): Boolean = true

        override suspend fun authHeaders(webId: String, httpMethod: String, uri: String): Map<String, String> =
            emptyMap()

        override fun updateDPoPNonce(webId: String, resourceUri: String, nonce: String) = Unit
    }

    private fun transport(fake: FakeSolidResourceManager): NotificationTransport =
        NotificationTransportImplementation.create(fake, InboxDiscovery(fake), Dispatchers.Unconfined)

    private fun authedTransport(fake: FakeSolidResourceManager): NotificationTransport =
        NotificationTransportImplementation.create(fake, InboxDiscovery(fake), Dispatchers.Unconfined, fakeAuth)

    @Test
    fun `post returns the created location on success`() = runBlocking<Unit> {
        val location = "https://bob.pod/inbox/123"
        val fake = FakeSolidResourceManager(onPost = { SolidResult.Success(location) })

        val result = transport(fake).post(
            webId = "https://alice.pod/card#me",
            inbox = "https://bob.pod/inbox/",
            contentType = HTTPAcceptType.TURTLE,
            body = ByteArray(0),
            slug = "offer",
        )

        assertEquals(SolidResult.Success(location.toString()), result)
    }

    @Test
    fun `post propagates the server http error code`() = runBlocking<Unit> {
        val fake = FakeSolidResourceManager(onPost = { SolidResult.Failure(SolidError.fromHttp(403, "Forbidden")) })

        val result = transport(fake).post(
            webId = "https://alice.pod/card#me",
            inbox = "https://bob.pod/inbox/",
            contentType = HTTPAcceptType.TURTLE,
            body = ByteArray(0),
            slug = null,
        )

        assertTrue(result is SolidResult.Failure && result.error.httpStatus == 403)
    }

    @Test
    fun `delete delegates to the resource manager`() = runBlocking<Unit> {
        val fake = FakeSolidResourceManager(onDelete = { SolidResult.Success(true) })

        val result = transport(fake).delete("https://alice.pod/card#me", "https://alice.pod/inbox/1")

        assertEquals(SolidResult.Success(true), result)
    }

    @Test
    fun `subscribe without an authenticated session fails`() = runBlocking<Unit> {
        val result = transport(FakeSolidResourceManager())
            .subscribe("https://alice.pod/card#me", "https://alice.pod/doc")

        assertTrue(result is SolidResult.Failure)
    }

    @Test
    fun `subscribe fails when the pod advertises no WebSocket subscription service`() = runBlocking<Unit> {
        val storageDesc = "https://alice.pod/.well-known/solid"
        val service = "https://alice.pod/.notifications/EventSourceChannel2023/"
        val quads = listOf(
            RdfQuad("https://alice.pod/", Notify.SUBSCRIPTION, service, null, null),
            RdfQuad(service, Notify.CHANNEL_TYPE, Notify.EVENT_SOURCE_CHANNEL_2023, null, null),
        )
        val fake = FakeSolidResourceManager(
            onHead = { SolidResult.Success(SolidMetadata.EMPTY.copy(storageDescriptionUri = storageDesc)) },
            onRead = { SolidResult.Success(SolidRDFResource(it, quads, null)) },
        )

        val result = authedTransport(fake).subscribe("https://alice.pod/card#me", "https://alice.pod/doc")

        assertTrue(result is SolidResult.Failure, "only WebSocketChannel2023 services count")
    }

    @Test
    fun `list surfaces an inbox read error without throwing`() = runBlocking<Unit> {
        val fake = FakeSolidResourceManager(onRead = { SolidResult.Failure(SolidError.fromHttp(403, "Forbidden")) })

        val result = transport(fake).list("https://alice.pod/card#me", "https://alice.pod/inbox/")

        assertTrue(result is SolidResult.Failure && result.error.httpStatus == 403)
    }

    @Test
    fun `discoverInbox finds an inbox advertised via a HEAD link`() = runBlocking<Unit> {
        val inbox = "https://alice.pod/inbox/"
        val fake = FakeSolidResourceManager(
            onRead = { SolidResult.Failure(SolidError.fromThrowable(RuntimeException("profile has no body"))) },
            onHead = { SolidResult.Success(SolidMetadata.EMPTY.copy(inboxUri = inbox)) },
        )

        val result = transport(fake).discoverInbox("https://alice.pod/profile/card#me")

        assertEquals(SolidResult.Success(inbox.toString()), result)
    }

    @Test
    fun `list leaves out an item that the server refuses and fails when the connection is gone`() = runBlocking<Unit> {
        val inbox = "https://alice.pod/inbox/"
        val members = listOf("${inbox}good", "${inbox}bad")
        fun inboxWith(error: SolidError) = transport(
            FakeSolidResourceManager(onRead = { uri ->
                when (uri) {
                    inbox -> SolidResult.Success(SolidContainer(inbox, quads = members.map { RdfQuad(inbox, LDP.CONTAINS, it) }))
                    "${inbox}bad" -> SolidResult.Failure(error)
                    else -> SolidResult.Success(SolidRDFResource(uri, emptyList(), null))
                }
            }),
        )
        suspend fun listed(error: SolidError) = inboxWith(error).list("https://alice.pod/card#me", inbox)

        for (error in listOf(SolidError.fromHttp(500), SolidError.fromHttp(403), SolidError.Malformed())) {
            assertEquals(listOf("${inbox}good"), listed(error).getOrThrow().map { it.uri }, error.message)
        }
        assertEquals(SolidErrorCode.NETWORK, listed(SolidError.Network()).errorOrNull()?.code)
    }

    @Test
    fun `subscribe tells a pod without the service from a pod that does not answer`() = runBlocking<Unit> {
        val fake = FakeSolidResourceManager(onHead = { SolidResult.Failure(SolidError.Network()) })

        val result = authedTransport(fake).subscribe("https://alice.pod/card#me", "https://alice.pod/doc")

        assertEquals(SolidErrorCode.NETWORK, result.errorOrNull()?.code)
    }

    @Test
    fun `discoverInbox returns null when nothing is advertised`() = runBlocking<Unit> {
        val fake = FakeSolidResourceManager(
            onRead = { SolidResult.Failure(SolidError.Malformed("profile has no body")) },
            onHead = { SolidResult.Success(SolidMetadata.EMPTY) },
        )

        val result = transport(fake).discoverInbox("https://alice.pod/profile/card#me")

        assertEquals(SolidResult.Success<String?>(null), result)
    }
}
