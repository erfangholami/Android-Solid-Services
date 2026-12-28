package com.erfangholami.solidservices.sharing

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.implementation.access.AccessBackend
import com.erfangholami.solidservices.resources.implementation.access.AcpBackend
import com.erfangholami.solidservices.resources.implementation.access.ReceiverAccess
import com.erfangholami.solidservices.resources.implementation.access.WacBackend
import com.erfangholami.solidservices.sharing.implementation.SharingManagerImplementation
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SharingEngineTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bob = ShareReceiver.WebIdReceiver("https://bob.pod/profile/card#me")
    private val podRoot = "https://alice.pod/"
    private val resource = "https://alice.pod/notes/n1"

    private lateinit var pod: InMemorySharingPod

    @BeforeTest
    fun setUp() {
        pod = InMemorySharingPod(alice, podRoot)
    }

    private fun manager() = SharingManagerImplementation.getInstance(pod)

    private fun receiversOnResource(): List<ReceiverAccess> =
        runBlocking { WacBackend(pod).listAccess(alice, resource) }

    @Test
    fun `a failed index write on a new share rolls back the WAC grant`() = runBlocking<Unit> {
        val result = manager().createShare(
            alice, resource, ShareMode.WRITE, bob, notifyReceiver = false,
        )

        assertTrue(result is SolidResult.Failure, "the index-write failure must surface")
        assertTrue(
            receiversOnResource().none { it.receiver == bob },
            "a rolled-back new share must leave the receiver with no access",
        )
    }

    @Test
    fun `a failed index write on a mode change keeps the receiver's live access`() = runBlocking<Unit> {
        WacBackend(pod).grant(alice, resource, ShareMode.READ, bob, isContainer = false)

        val result = manager().createShare(
            alice, resource, ShareMode.WRITE, bob, notifyReceiver = false,
        )

        assertTrue(result is SolidResult.Failure)
        val bobShare = receiversOnResource().singleOrNull { it.receiver == bob }
        assertNotNull(bobShare, "a mode-change index failure must NOT revoke live access")
    }

    @Test
    fun `a private resource has no other people with WAC and with ACP`() = runBlocking<Unit> {
        mapOf<String, (SolidResourceManager) -> AccessBackend>(".acl" to ::WacBackend, ".acr" to ::AcpBackend).forEach { (rules, backendFor) ->
            val pod = InMemorySharingPod(alice, podRoot, rules)
            val backend = backendFor(pod)
            backend.grant(alice, resource, ShareMode.READ, bob, isContainer = false)
            backend.grant(alice, resource, ShareMode.WRITE, ShareReceiver.Public, isContainer = false)
            assertEquals(2, backend.listAccess(alice, resource).size, rules)

            SharingManagerImplementation.getInstance(pod).makePrivate(alice, resource).getOrThrow()

            assertEquals(emptyList(), backend.listAccess(alice, resource), rules)
        }
    }
}
