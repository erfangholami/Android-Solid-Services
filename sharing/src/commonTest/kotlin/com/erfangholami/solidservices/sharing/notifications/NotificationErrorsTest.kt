package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** An app shows a different message for each of these errors, thus the manager must not hide them. */
class NotificationErrorsTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bob = "https://bob.pod/profile/card#me"
    private val inbox = "https://bob.pod/inbox/"
    private val resource = "https://bob.pod/notes/n1"

    private fun errorOfRequest(inboxOfBob: String?, answer: SolidError): SolidError? {
        val profile = WebId(bob, listOfNotNull(inboxOfBob?.let { RdfQuad(bob, LDP.INBOX, it) }))
        val rm = FakeSolidResourceManager(
            onReadPublic = { SolidResult.Success(profile) },
            onRead = { SolidResult.Failure(SolidError.fromHttp(403)) },
            onPost = { SolidResult.Failure(answer) },
        )
        val manager = NotificationsManagerImplementation(rm, SolidShareNotificationProfile)
        return runBlocking { manager.sendRequest(alice, bob, resource, ShareMode.READ, null) }.errorOrNull()
    }

    @Test
    fun `a receiver without an inbox is told apart from an unknown failure`() {
        assertEquals(SolidError.NoInbox(bob), errorOfRequest(inboxOfBob = null, SolidError.fromHttp(404)))
    }

    @Test
    fun `the answer of the inbox decides which error it is`() {
        assertEquals(SolidError.InboxUnauthorized(inbox), errorOfRequest(inbox, SolidError.fromHttp(401)))
        assertEquals(SolidError.InboxForbidden(inbox), errorOfRequest(inbox, SolidError.fromHttp(403)))
        assertEquals(SolidError.NotificationDelivery(inbox, 500), errorOfRequest(inbox, SolidError.fromHttp(500)))
        assertEquals(SolidError.NotificationDelivery(inbox), errorOfRequest(inbox, SolidError.Network()))
    }

    @Test
    fun `a receiver whose inbox did not answer is not a receiver without an inbox`() {
        val profile = WebId(bob, listOf(RdfQuad(bob, PIM.STORAGE, "https://bob.pod/")))
        fun codeOf(ofProfile: SolidError?, ofInbox: SolidError): SolidError? {
            val rm = FakeSolidResourceManager(
                onReadPublic = { if (ofProfile == null) SolidResult.Success(profile) else SolidResult.Failure(ofProfile) },
                onPost = { SolidResult.Failure(ofInbox) },
            )
            val manager = NotificationsManagerImplementation(rm, SolidShareNotificationProfile)
            return runBlocking { manager.sendRequest(alice, bob, resource, ShareMode.READ, null) }.errorOrNull()
        }

        assertEquals(SolidError.NoInbox(bob), codeOf(ofProfile = null, SolidError.fromHttp(404)))
        assertEquals(SolidError.NotificationDelivery(inbox), codeOf(ofProfile = null, SolidError.Network()))
        assertEquals(SolidError.NotificationDelivery(inbox, 503), codeOf(ofProfile = null, SolidError.fromHttp(503)))
        assertEquals(SolidError.Network(), codeOf(ofProfile = SolidError.Network(), SolidError.fromHttp(404)))
    }

    @Test
    fun `a notification that cannot be deleted keeps the answer of the server`() {
        val rm = FakeSolidResourceManager(onDelete = { SolidResult.Failure(SolidError.fromHttp(403)) })
        val manager = NotificationsManagerImplementation(rm, SolidShareNotificationProfile)

        val result = runBlocking { manager.deleteNotification(alice, "${inbox}n1") }

        assertEquals(SolidError.Forbidden(), result.errorOrNull())
    }
}
