package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.AS
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.model.rdf.ShareNotificationRDF
import com.erfangholami.solidservices.sharing.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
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
        NotificationsManagerImplementation(resourceManager, SolidShareNotificationProfile).compactInbox(bob, olderThan).getOrThrow()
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
    fun `an offer that came after the Undo stays`() {
        item("offer-1", AS.OFFER, "a", "2026-01-01T00:00:00Z")
        item("update-1", AS.UPDATE, "a", "2026-01-02T00:00:00Z")
        item("undo", AS.UNDO, "a", "2026-01-03T00:00:00Z")
        item("offer-2", AS.OFFER, "a", "2026-01-04T00:00:00Z")
        item("undo-b", AS.UNDO, "b", "2026-01-01T00:00:00Z")
        item("offer-b", AS.OFFER, "b", "2026-01-02T00:00:00Z")

        assertEquals(3, compact())

        assertEquals(setOf("${inbox}offer-1", "${inbox}update-1", "${inbox}undo"), deleted.toSet())
    }

    @Test
    fun `an offer without a time goes away with its Undo`() {
        item("offer", AS.OFFER, "a", null)
        item("undo", AS.UNDO, "a", "2026-01-03T00:00:00Z")

        assertEquals(2, compact())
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
