package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.notifications.implementation.InboxProvisioner
import com.erfangholami.solidservices.sharing.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnsureInboxTest {

    private val webId = "https://id.inrupt.com/bob"
    private val storage = "https://storage.inrupt.com/abc/"
    private val extended = "${storage}profile"
    private val inbox = "${storage}inbox/"

    @Test
    fun `an inbox advertised only in a private extended profile gets that profile made public`() {
        val webIdDoc = WebId(
            webId,
            listOf(
                RdfQuad(webId, FOAF.IS_PRIMARY_TOPIC_OF, extended),
                RdfQuad(webId, PIM.STORAGE, storage),
            ),
        )
        val extendedDoc = WebId(extended, listOf(RdfQuad(webId, LDP.INBOX, inbox)))
        val backend = RecordingAccessBackend()
        val rm = FakeSolidResourceManager(
            onRead = { uri ->
                when (uri) {
                    webId -> SolidResult.Success(webIdDoc)
                    extended -> SolidResult.Success(extendedDoc)
                    else -> SolidResult.Failure(SolidError.fromHttp(404, "x"))
                }
            },
            onHeadPublic = { uri ->
                if (uri == extended) {
                    SolidResult.Failure(SolidError.fromHttp(401, "private"))
                } else {
                    SolidResult.Success(SolidMetadata.EMPTY)
                }
            },
        )
        val manager = NotificationsManagerImplementation(
            rm,
            SolidShareNotificationProfile,
            InboxProvisioner(rm) { _, _ -> backend },
        )

        val result = runBlocking { manager.ensureInbox(webId) }

        assertEquals(inbox, result.getOrThrow())
        assertTrue(
            RecordedGrant(inbox, ShareMode.APPEND, ShareReceiver.Public, true, false) in backend.grants,
            "the inbox keeps its public append",
        )
        assertTrue(
            RecordedGrant(extended, ShareMode.READ, ShareReceiver.Public, false, false) in backend.grants,
            "the advertising document becomes public-readable",
        )
    }

    @Test
    fun `an inbox in the WebID document itself triggers no profile grant`() {
        val webIdDoc = WebId(
            webId,
            listOf(RdfQuad(webId, LDP.INBOX, inbox), RdfQuad(webId, PIM.STORAGE, storage)),
        )
        val backend = RecordingAccessBackend()
        val rm = FakeSolidResourceManager(
            onRead = { SolidResult.Success(webIdDoc) },
            onHeadPublic = { SolidResult.Failure(SolidError.fromHttp(401, "private")) },
        )
        val manager = NotificationsManagerImplementation(
            rm,
            SolidShareNotificationProfile,
            InboxProvisioner(rm) { _, _ -> backend },
        )

        runBlocking { manager.ensureInbox(webId) }

        assertEquals(
            listOf(RecordedGrant(inbox, ShareMode.APPEND, ShareReceiver.Public, true, false)),
            backend.grants,
        )
    }
}
