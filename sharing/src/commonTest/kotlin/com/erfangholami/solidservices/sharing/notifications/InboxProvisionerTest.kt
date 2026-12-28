package com.erfangholami.solidservices.sharing.notifications

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.sharing.notifications.implementation.InboxProvisioner
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InboxProvisionerTest {

    private val webId = "https://id.inrupt.com/alice"
    private val extended = "https://storage.inrupt.com/abc/profile"
    private val inbox = "https://storage.inrupt.com/abc/inbox/"

    @Test
    fun `ensurePublicRead grants public read on a document nobody else can read`() {
        val backend = RecordingAccessBackend()
        val rm = FakeSolidResourceManager(
            onHeadPublic = { SolidResult.Failure(SolidError.fromHttp(401, "private")) },
        )

        val granted = runBlocking {
            InboxProvisioner(rm) { _, _ -> backend }.ensurePublicRead(webId, extended)
        }

        assertTrue(granted)
        assertEquals(
            listOf(RecordedGrant(extended, ShareMode.READ, ShareReceiver.Public, false, false)),
            backend.grants,
        )
    }

    @Test
    fun `ensurePublicRead leaves an already public document alone`() {
        val backend = RecordingAccessBackend()
        val rm = FakeSolidResourceManager(
            onHeadPublic = { SolidResult.Success(SolidMetadata.EMPTY) },
        )

        val granted = runBlocking {
            InboxProvisioner(rm) { _, _ -> backend }.ensurePublicRead(webId, extended)
        }

        assertFalse(granted)
        assertTrue(backend.grants.isEmpty())
    }

    @Test
    fun `grantPublicAppend grants append only on the container`() {
        val backend = RecordingAccessBackend()
        val rm = FakeSolidResourceManager()

        runBlocking { InboxProvisioner(rm) { _, _ -> backend }.grantPublicAppend(webId, inbox) }

        assertEquals(
            listOf(RecordedGrant(inbox, ShareMode.APPEND, ShareReceiver.Public, true, false)),
            backend.grants,
        )
    }
}
