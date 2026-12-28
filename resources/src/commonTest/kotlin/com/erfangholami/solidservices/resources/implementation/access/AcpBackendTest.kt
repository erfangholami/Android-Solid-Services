package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResultException
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.ACP
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AcpBackendTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bob = "https://bob.pod/profile/card#me"
    private val carol = "https://carol.pod/profile/card#me"
    private val resource = "https://alice.pod/notes/n1"
    private val container = "https://alice.pod/shared/"

    private lateinit var pod: InMemoryAccessPod
    private lateinit var backend: AcpBackend

    @BeforeTest
    fun setUp() {
        pod = InMemoryAccessPod()
        backend = AcpBackend(pod)
    }

    private fun grant(res: String, mode: ShareMode, receiver: ShareReceiver, container: Boolean = false) =
        runBlocking { backend.grant(alice, res, mode, receiver, isContainer = container) }

    private fun assertUnsupported(block: () -> Unit) {
        val thrown = assertFailsWith<SolidResultException> { block() }
        assertEquals(SolidErrorCode.UNSUPPORTED_AUTH_BACKEND, thrown.error.code)
    }

    private fun shares(res: String) = runBlocking { backend.listAccess(alice, res) }

    private fun acrQuadsOf(res: String) = runBlocking {
        pod.read(alice, pod.aclUriFor(res).toString(), resourceClass<SolidRDFResource>()).getOrThrow().getAllQuads()
    }

    private fun hasOwnerControl(res: String): Boolean {
        val quads = acrQuadsOf(res)
        val ownerMatches = quads.any { it.predicate == ACP.AGENT && it.`object` == alice }
        val controlAllowed = quads.any { it.predicate == ACP.ALLOW && it.`object` == ACL.CONTROL }
        return ownerMatches && controlAllowed
    }

    private fun publicPolicyModes(res: String): Set<String> {
        val quads = acrQuadsOf(res)
        val publicMatchers = quads
            .filter { it.predicate == ACP.AGENT && it.`object` == ACP.PUBLIC_AGENT }
            .map { it.subject }
            .toSet()
        val policies = quads
            .filter { it.predicate == ACP.ALL_OF && it.`object` in publicMatchers }
            .map { it.subject }
            .toSet()
        return quads
            .filter { it.subject in policies && it.predicate == ACP.ALLOW }
            .map { it.`object` }
            .toSet()
    }

    @Test
    fun `grant Edit surfaces as a single Edit row for the receiver`() {
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val list = shares(resource)
        assertEquals(1, list.size)
        assertEquals(ShareMode.WRITE, list.single().mode)
        assertEquals(ShareReceiver.WebIdReceiver(bob), list.single().receiver)
        assertTrue(hasOwnerControl(resource), "owner self-control policy must be present")
    }

    @Test
    fun `container grant adds acp memberAccessControl for inheritance`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)
        assertTrue(
            acrQuadsOf(container).any { it.predicate == ACP.MEMBER_ACCESS_CONTROL },
            "a container grant must mirror accessControl as memberAccessControl",
        )
    }

    @Test
    fun `append-only grant with implied modes off allows only Append`() {
        runBlocking {
            backend.grant(
                alice, container, ShareMode.APPEND, ShareReceiver.Public,
                isContainer = true, includeImpliedModes = false,
            )
        }
        val publicShare = shares(container).single { it.receiver == ShareReceiver.Public }
        assertEquals(ShareMode.APPEND, publicShare.mode)
        assertEquals(
            setOf(ACL.APPEND),
            publicPolicyModes(container),
            "the public policy must allow only Append, with no implied Read",
        )
    }

    @Test
    fun `public grant round-trips as the Public receiver`() {
        grant(resource, ShareMode.READ, ShareReceiver.Public)
        assertEquals(ShareReceiver.Public, shares(resource).single().receiver)
    }

    @Test
    fun `re-granting a receiver replaces their policy without duplicate rows`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val list = shares(resource)
        assertEquals(1, list.size)
        assertEquals(ShareMode.WRITE, list.single().mode)
    }

    @Test
    fun `two receivers each get their own policy`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))

        val byReceiver = shares(resource).associate { it.receiver to it.mode }
        assertEquals(ShareMode.READ, byReceiver[ShareReceiver.WebIdReceiver(bob)])
        assertEquals(ShareMode.WRITE, byReceiver[ShareReceiver.WebIdReceiver(carol)])
    }

    @Test
    fun `revoke removes the receiver policy but keeps owner control`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

        assertTrue(shares(resource).isEmpty())
        assertTrue(hasOwnerControl(resource), "revoke must not strip the owner's own control")
    }

    @Test
    fun `revoking one of two receivers leaves the other intact`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

        assertEquals(ShareReceiver.WebIdReceiver(carol), shares(resource).single().receiver)
    }

    @Test
    fun `grant fails fast on an unreadable ACR instead of wiping co-shares`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        pod.unreadable += pod.aclUriFor(resource).toString()
        val putsBefore = pod.putLog.size

        assertUnsupported {
            grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(carol))
        }
        assertEquals(
            putsBefore, pod.putLog.size,
            "an indeterminate ACR must not be overwritten (which would drop Bob's grant)",
        )
    }

    @Test
    fun `revoke fails fast on an unreadable ACR`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        pod.unreadable += pod.aclUriFor(resource).toString()
        val putsBefore = pod.putLog.size

        assertUnsupported {
            runBlocking {
                backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false)
            }
        }
        assertEquals(putsBefore, pod.putLog.size)
    }

    @Test
    fun `grant rejects a group receiver on ACP and writes nothing`() {
        assertUnsupported {
            grant(resource, ShareMode.READ, ShareReceiver.GroupReceiver("https://alice.pod/groups/friends#this"))
        }
        assertTrue(pod.putLog.isEmpty(), "no ACR may be written for a rejected group grant")
    }
}
