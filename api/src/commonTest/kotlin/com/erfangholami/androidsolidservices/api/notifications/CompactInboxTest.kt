package com.erfangholami.androidsolidservices.api.notifications

import com.erfangholami.androidsolidservices.api.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.model.resource.SolidContainer
import com.erfangholami.androidsolidservices.shared.model.resource.SolidMetadata
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ShareNotificationRDF
import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.vocab.ACL
import com.erfangholami.androidsolidservices.shared.vocab.AS
import com.erfangholami.androidsolidservices.shared.vocab.LDP
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class CompactInboxTest {

    private val bob = "https://bob.pod/profile/card#me"
    private val alice = "https://alice.pod/profile/card#me"
    private val inbox = "https://bob.pod/inbox/"
    private val items = linkedMapOf<String, ShareNotificationRDF>()
    private val deleted = mutableListOf<String>()
    private val resourceManager = FakeSolidResourceManager(
        onRead = { uri ->
            when (uri) {
                bob -> SolidResult.Success(WebId(bob, listOf(RdfQuad(bob, LDP.INBOX, inbox))))
                inbox -> SolidResult.Success(SolidContainer(inbox, items.keys.map { RdfQuad(inbox, LDP.CONTAINS, it) }))
                else -> items[uri]?.let { SolidResult.Success(it) } ?: SolidResult.Failure(SolidError.NotFound())
            }
        },
        onReadPublic = { SolidResult.Failure(SolidError.NotFound()) },
        onHead = { SolidResult.Success(SolidMetadata.EMPTY.copy(ownerUri = alice)) },
        onDelete = { uri ->
            deleted += uri
            SolidResult.Success(true)
        },
    )

    @BeforeTest
    fun setUp() = NotificationsManagerImplementation.resetForTest()

    @AfterTest
    fun tearDown() = NotificationsManagerImplementation.resetForTest()

    private fun item(name: String, type: String, resource: String, published: String?) {
        val uri = inbox + name
        val subject = "$uri#it"
        items[uri] = ShareNotificationRDF(
            uri,
            quads = listOfNotNull(
                RdfQuad(subject, RDF.TYPE, type),
                RdfQuad(subject, AS.ACTOR, alice),
                RdfQuad(subject, AS.OBJECT, "https://alice.pod/$resource"),
                RdfQuad(subject, ACL.MODE, ACL.READ),
                published?.let { RdfQuad(subject, AS.PUBLISHED, it) },
            ),
        )
    }

    private fun compact(olderThan: String? = null): Int = runBlocking {
        NotificationsManagerImplementation.getInstance(resourceManager).compactInbox(bob, olderThan).getOrThrow()
    }

    @Test
    fun `an offer that was taken back goes away with its Undo`() {
        item("offer-a", AS.OFFER, "a", "2026-01-01T00:00:00Z")
        item("undo-a", AS.UNDO, "a", "2026-01-02T00:00:00Z")
        item("offer-b", AS.OFFER, "b", "2026-01-01T00:00:00Z")

        assertEquals(2, compact())

        assertEquals(setOf("${inbox}offer-a", "${inbox}undo-a"), deleted.toSet())
    }

    @Test
    fun `items before the given time go away`() {
        item("old", AS.OFFER, "a", "2026-01-01T00:00:00Z")
        item("other-zone", AS.OFFER, "b", "2026-02-01T00:30:00+01:00")
        item("new", AS.OFFER, "c", "2026-02-01T00:00:00.5Z")
        item("without-a-time", AS.OFFER, "d", null)
        item("not-a-time", AS.OFFER, "e", "yesterday")

        assertEquals(2, compact("2026-02-01T00:00:00Z"))

        assertEquals(setOf("${inbox}old", "${inbox}other-zone"), deleted.toSet())
    }

    @Test
    fun `a limit that is not a time deletes nothing`() {
        item("old", AS.OFFER, "a", "2026-01-01T00:00:00Z")

        assertEquals(0, compact("a month ago"))
    }
}
