package com.erfangholami.androidsolidservices.api.access

import com.erfangholami.androidsolidservices.shared.model.access.AclAuthorization
import com.erfangholami.androidsolidservices.shared.model.access.SolidACLResource
import com.erfangholami.androidsolidservices.shared.model.resource.resourceClass
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver
import com.erfangholami.androidsolidservices.shared.vocab.ACL
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WacBackendTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bob = "https://bob.pod/profile/card#me"
    private val carol = "https://carol.pod/profile/card#me"
    private val resource = "https://alice.pod/notes/n1"
    private val container = "https://alice.pod/shared/"

    private lateinit var pod: InMemoryAccessPod
    private lateinit var backend: WacBackend

    @BeforeTest
    fun setUp() {
        pod = InMemoryAccessPod()
        backend = WacBackend(pod)
    }

    private fun aclOf(res: String): SolidACLResource = runBlocking {
        pod.read(alice, pod.aclUriFor(res).toString(), resourceClass<SolidACLResource>()).getOrThrow()
    }

    private fun grant(res: String, mode: ShareMode, receiver: ShareReceiver, container: Boolean = false) =
        runBlocking { backend.grant(alice, res, mode, receiver, isContainer = container) }

    private fun List<AclAuthorization>.forAgent(webId: String) =
        singleOrNull { auth -> auth.agents.any { it.toString() == webId } }

    private fun List<AclAuthorization>.ownerRule(webId: String) =
        single { auth -> auth.agents.any { it.toString() == webId } && ACL.CONTROL in auth.modes }

    @Test
    fun `grant Edit writes Read plus Write and re-asserts owner control`() {
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val auths = aclOf(resource).getAuthorizations()
        val bobRule = auths.forAgent(bob)!!
        assertEquals(setOf(ACL.READ, ACL.WRITE), bobRule.modes)
        assertEquals(listOf(resource), bobRule.accessTo)
        assertTrue(bobRule.default.isEmpty(), "a non-container grant carries no acl:default")

        assertEquals(setOf(ACL.READ, ACL.WRITE, ACL.CONTROL), auths.ownerRule(alice).modes)
    }

    @Test
    fun `grant Add writes Read plus Append`() {
        grant(resource, ShareMode.APPEND, ShareReceiver.WebIdReceiver(bob))
        assertEquals(setOf(ACL.READ, ACL.APPEND), aclOf(resource).getAuthorizations().forAgent(bob)!!.modes)
    }

    @Test
    fun `grant on a container sets acl default so descendants inherit`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)
        val bobRule = aclOf(container).getAuthorizations().forAgent(bob)!!
        assertEquals(listOf(container), bobRule.default)
        assertEquals(setOf(ACL.READ), bobRule.modes)
    }

    @Test
    fun `listShares on a child with no own ACL surfaces the container's inherited default grant`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)

        val child = "${container}note-x"
        val list = runBlocking { backend.listShares(alice, child) }

        assertEquals(1, list.size)
        assertEquals(ShareReceiver.WebIdReceiver(bob), list.single().receiver)
        assertEquals(ShareMode.READ, list.single().mode)
    }

    @Test
    fun `append-only grant with implied modes off writes Append with no Read`() {
        runBlocking {
            backend.grant(
                alice, container, ShareMode.APPEND, ShareReceiver.Public,
                isContainer = true, includeImpliedModes = false,
            )
        }
        val publicRule = aclOf(container).getAuthorizations()
            .single { it.agentClasses.any { c -> c.toString() == ShareReceiver.Public.toRdfSubject() } }
        assertEquals(setOf(ACL.APPEND), publicRule.modes)
        assertFalse(ACL.READ in publicRule.modes, "an inbox append grant must not leak Read")
    }

    @Test
    fun `listShares collapses implied modes to one strongest row and hides the owner`() {
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val shares = runBlocking { backend.listShares(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareMode.WRITE, shares.single().mode)
        assertEquals(ShareReceiver.WebIdReceiver(bob), shares.single().receiver)
    }

    @Test
    fun `re-granting a receiver replaces their level without duplicate rows`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val shares = runBlocking { backend.listShares(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareMode.WRITE, shares.single().mode)
    }

    @Test
    fun `two receivers each get their own row`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))

        val shares = runBlocking { backend.listShares(alice, resource) }
            .associate { it.receiver to it.mode }
        assertEquals(ShareMode.READ, shares[ShareReceiver.WebIdReceiver(bob)])
        assertEquals(ShareMode.WRITE, shares[ShareReceiver.WebIdReceiver(carol)])
    }

    @Test
    fun `revoke removes the receiver but keeps the owner rule`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

        assertTrue(runBlocking { backend.listShares(alice, resource) }.isEmpty())
        assertEquals(
            setOf(ACL.READ, ACL.WRITE, ACL.CONTROL),
            aclOf(resource).getAuthorizations().ownerRule(alice).modes,
        )
    }

    @Test
    fun `revoking one of two receivers leaves the other intact`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

        val shares = runBlocking { backend.listShares(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareReceiver.WebIdReceiver(carol), shares.single().receiver)
    }

    @Test
    fun `a 412 on the ACL write is retried and the grant still lands`() {
        pod.failNextPutWith412 = true
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))

        assertEquals(1, runBlocking { backend.listShares(alice, resource) }.size)
        assertTrue(pod.putLog.size >= 2, "the write should have been retried after the 412")
    }

    @Test
    fun `a grant keeps the blank nodes of an ACL that another app wrote`() {
        val acl = pod.aclUriFor(resource)
        val turtleOfAnotherApp = """
            _:group <${RDF.TYPE}> <${ACL.AUTHORIZATION}> .
            _:group <${ACL.ACCESS_TO}> <$resource> .
            _:group <${ACL.AGENT}> <$carol> .
            _:group <${ACL.MODE}> <${ACL.READ}> .
        """.trimIndent()
        runBlocking { pod.putRaw(alice, acl, "application/n-triples", turtleOfAnotherApp.encodeToByteArray(), null, null) }

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))

        val written = pod.textOf(acl)
        assertTrue("_:group <${ACL.AGENT}> <$carol> ." in written, written)
        assertFalse("<_:" in written, "a blank node is not an IRI:\n$written")
        assertEquals(setOf(ACL.READ), aclOf(resource).getAuthorizations().forAgent(carol)!!.modes)
        assertEquals(setOf(ACL.READ), aclOf(resource).getAuthorizations().forAgent(bob)!!.modes)
    }
}
