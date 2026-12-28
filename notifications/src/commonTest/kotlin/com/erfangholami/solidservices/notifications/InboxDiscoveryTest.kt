package com.erfangholami.solidservices.notifications

import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.RDFS
import com.erfangholami.solidservices.notifications.implementation.InboxDiscovery
import com.erfangholami.solidservices.notifications.implementation.OwnInbox
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InboxDiscoveryTest {

    private val target = "https://carol.pod/profile/card#me"
    private val asWebId = "https://alice.pod/profile/card#me"

    private fun profile(vararg quads: RdfQuad): WebId =
        WebId(target, quads.toList())

    @Test
    fun `resolveInboxOf returns null when the target advertises no inbox`() {
        val profile = profile(RdfQuad(target, PIM.STORAGE, "https://carol.pod/", null, null))
        val rm = FakeSolidResourceManager(
            onReadPublic = { SolidResult.Success(profile) },
            onRead = { SolidResult.Success(profile) },
            onHeadPublic = { SolidResult.Success(SolidMetadata.EMPTY) },
        )

        val inbox = runBlocking { InboxDiscovery(rm).resolveInboxOf(target, asWebId) }

        assertNull(inbox, "no {storage}inbox/ fabrication when the target declares no inbox")
    }

    @Test
    fun `resolveInboxOf returns the advertised ldp inbox`() {
        val profile = profile(
            RdfQuad(target, LDP.INBOX, "https://carol.pod/inbox/", null, null),
            RdfQuad(target, PIM.STORAGE, "https://carol.pod/", null, null),
        )
        val rm = FakeSolidResourceManager(onReadPublic = { SolidResult.Success(profile) })

        val inbox = runBlocking { InboxDiscovery(rm).resolveInboxOf(target, asWebId) }

        assertEquals("https://carol.pod/inbox/", inbox)
    }

    @Test
    fun `guessInboxOf derives the conventional inbox from the public storage`() {
        val profile = profile(RdfQuad(target, PIM.STORAGE, "https://carol.pod", null, null))
        val rm = FakeSolidResourceManager(onReadPublic = { SolidResult.Success(profile) })

        val guess = runBlocking { InboxDiscovery(rm).guessInboxOf(target) }

        assertEquals("https://carol.pod/inbox/", guess)
    }

    @Test
    fun `guessInboxOf is null without a public storage`() {
        val rm = FakeSolidResourceManager(onReadPublic = { SolidResult.Success(profile()) })

        assertNull(runBlocking { InboxDiscovery(rm).guessInboxOf(target) })
    }

    @Test
    fun `resolveOwnInboxDetailed names the extended document that advertises the inbox`() {
        val extended = "https://carol.pod/profile/extended"
        val primary = profile(RdfQuad(target, FOAF.IS_PRIMARY_TOPIC_OF, extended, null, null))
        val extendedDoc = WebId(
            extended,
            listOf(RdfQuad(target, LDP.INBOX, "https://carol.pod/inbox/", null, null)),
        )
        val rm = FakeSolidResourceManager(onRead = { uri ->
            when (uri) {
                target -> SolidResult.Success(primary)
                extended -> SolidResult.Success(extendedDoc)
                else -> SolidResult.Failure(SolidError.fromHttp(404, "x"))
            }
        })

        val own = runBlocking { InboxDiscovery(rm).resolveOwnInboxDetailed(target) }

        assertEquals(OwnInbox("https://carol.pod/inbox/", advertisedIn = extended), own)
    }

    @Test
    fun `a profile that does not answer is not a person without an inbox`() {
        val storage = RdfQuad(target, PIM.STORAGE, "https://carol.pod/")
        val own = "https://carol.pod/profile/extended"
        val foreign = "https://gone.example/more"
        fun own(vararg failing: Pair<String, SolidError>) = FakeSolidResourceManager(onRead = { uri ->
            failing.toMap()[uri]?.let { SolidResult.Failure(it) }
                ?: SolidResult.Success(if (uri == target) profile(storage, RdfQuad(target, RDFS.SEE_ALSO, own), RdfQuad(target, RDFS.SEE_ALSO, foreign)) else WebId(uri, emptyList()))
        })

        assertEquals(SolidErrorCode.NETWORK, failureOf { InboxDiscovery(own(target to SolidError.Network())).resolveOwnInbox(target) })
        assertEquals(SolidErrorCode.SERVER_ERROR, failureOf { InboxDiscovery(own(own to SolidError.fromHttp(503))).resolveOwnInbox(target) })
        assertNull(runBlocking { InboxDiscovery(own(own to SolidError.fromHttp(404), foreign to SolidError.Network())).resolveOwnInbox(target) })
    }

    @Test
    fun `the inbox of another person is not known when the profile does not answer`() {
        fun other(error: SolidError) = InboxDiscovery(FakeSolidResourceManager(onReadPublic = { SolidResult.Failure(error) }))

        assertEquals(SolidErrorCode.TIMEOUT, failureOf { other(SolidError.Timeout()).resolveInboxOf(target, asWebId) })
        assertNull(runBlocking { other(SolidError.fromHttp(401)).resolveInboxOf(target, asWebId) }, "a closed profile names no inbox")
    }

    private fun failureOf(discover: suspend () -> String?): SolidErrorCode? =
        runBlocking { solidCatching { discover() } }.errorOrNull()?.code

    @Test
    fun `resolveOwnInboxDetailed reports no advertising document for an inbox in the WebID document`() {
        val primary = profile(RdfQuad(target, LDP.INBOX, "https://carol.pod/inbox/", null, null))
        val rm = FakeSolidResourceManager(onRead = { SolidResult.Success(primary) })

        val own = runBlocking { InboxDiscovery(rm).resolveOwnInboxDetailed(target) }

        assertEquals(OwnInbox("https://carol.pod/inbox/", advertisedIn = null), own)
    }
}
