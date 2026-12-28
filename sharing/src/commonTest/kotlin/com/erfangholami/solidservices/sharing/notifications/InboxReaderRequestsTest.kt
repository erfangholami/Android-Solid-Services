package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.AS
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.SAI
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.model.rdf.ShareRequestRDF
import com.erfangholami.solidservices.sharing.notifications.implementation.InboxReader
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class InboxReaderRequestsTest {

    private val readerWebId = "https://alice.pod/profile/card#me"
    private val readerStorage = "https://alice.pod/"
    private val inboxUri = "https://alice.pod/inbox/"
    private val itemUri = "https://alice.pod/inbox/req1"
    private val requester = "https://bob.pod/profile/card#me"

    private fun readerProfile() = WebId(
        readerWebId,
        listOf(
            RdfQuad(readerWebId, LDP.INBOX, inboxUri),
            RdfQuad(readerWebId, PIM.STORAGE, readerStorage),
        ),
    )

    private fun inboxContainer(items: List<String>) = SolidContainer(
        inboxUri,
        "application/ld+json",
        items.map { RdfQuad(inboxUri, LDP.CONTAINS, it) },
    )

    private fun request(resourceUri: String, typed: Boolean = true) = ShareRequestRDF(
        itemUri,
        quads = buildList {
            if (typed) add(RdfQuad("$itemUri#req", RDF.TYPE, SAI.ACCESS_REQUEST))
            add(RdfQuad("$itemUri#req", AS.ACTOR, requester))
            add(RdfQuad("$itemUri#req", AS.OBJECT, resourceUri))
            add(RdfQuad("$itemUri#req", ACL.MODE, ACL.READ))
        },
    )

    private fun reader(resourceUri: String, typed: Boolean = true, failing: Pair<String, SolidError>? = null): InboxReader {
        val fake = FakeSolidResourceManager(
            onRead = { uri ->
                when (uri) {
                    failing?.first -> SolidResult.Failure(failing.second)
                    readerWebId -> SolidResult.Success(readerProfile())
                    inboxUri -> SolidResult.Success(inboxContainer(listOf(itemUri)))
                    itemUri -> SolidResult.Success(request(resourceUri, typed))
                    else -> SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
            onReadPublic = { uri ->
                if (uri.toString() == readerWebId) {
                    SolidResult.Success(readerProfile())
                } else {
                    SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
                }
            },
        )
        return InboxReader(fake, InboxDiscovery(fake), SolidShareNotificationProfile)
    }

    @Test
    fun `a request for the reader's own resource is surfaced`() = runBlocking<Unit> {
        val resource = "https://alice.pod/photos/summer/"
        val requests = reader(resource).listRequests(readerWebId)
        assertEquals(listOf(resource), requests.map { it.resourceUri })
        assertEquals(requester, requests.single().requesterWebId)
        assertEquals(ShareMode.READ, requests.single().requestedMode)
    }

    @Test
    fun `a request for a resource the reader does not own is dropped`() = runBlocking<Unit> {
        val foreign = "https://carol.pod/private/thing"
        val requests = reader(foreign).listRequests(readerWebId)
        assertEquals(emptyList<Any>(), requests.map { it.resourceUri })
    }

    @Test
    fun `an inbox that does not answer is not an empty inbox`() = runBlocking<Unit> {
        val resource = "https://alice.pod/photos/summer/"
        suspend fun codeWhenFailing(address: String, error: SolidError): SolidErrorCode? =
            solidCatching { reader(resource, failing = address to error).listRequests(readerWebId).map { it.resourceUri } }
                .onSuccess { assertEquals(emptyList(), it) }
                .errorOrNull()?.code

        assertEquals(SolidErrorCode.NETWORK, codeWhenFailing(readerWebId, SolidError.Network()))
        assertEquals(SolidErrorCode.NETWORK, codeWhenFailing(inboxUri, SolidError.Network()))
        assertEquals(SolidErrorCode.SERVER_ERROR, codeWhenFailing(inboxUri, SolidError.fromHttp(503)))
        assertEquals(SolidErrorCode.INBOX_FORBIDDEN, codeWhenFailing(inboxUri, SolidError.fromHttp(403)))
        assertEquals(SolidErrorCode.TIMEOUT, codeWhenFailing(itemUri, SolidError.Timeout()))
        assertEquals(null, codeWhenFailing(inboxUri, SolidError.fromHttp(404)), "an inbox that is not there has no items")
        assertEquals(null, codeWhenFailing(itemUri, SolidError.fromHttp(500)), "one bad item of a stranger does not block the inbox")
    }

    @Test
    fun `an item without an AccessRequest type is ignored`() = runBlocking<Unit> {
        val resource = "https://alice.pod/photos/summer/"
        val requests = reader(resource, typed = false).listRequests(readerWebId)
        assertEquals(emptyList<Any>(), requests.map { it.resourceUri })
    }
}
