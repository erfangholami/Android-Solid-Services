package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.access.AclAuthorization
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.access.SolidACLResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResultException
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.RDF
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    fun `listAccess on a child with no own ACL surfaces the container's inherited default grant`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)

        val child = "${container}note-x"
        val list = runBlocking { backend.listAccess(alice, child) }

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
    fun `listAccess collapses implied modes to one strongest row and hides the owner`() {
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val shares = runBlocking { backend.listAccess(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareMode.WRITE, shares.single().mode)
        assertEquals(ShareReceiver.WebIdReceiver(bob), shares.single().receiver)
    }

    @Test
    fun `re-granting a receiver replaces their level without duplicate rows`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        val shares = runBlocking { backend.listAccess(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareMode.WRITE, shares.single().mode)
    }

    @Test
    fun `two receivers each get their own row`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))

        val shares = runBlocking { backend.listAccess(alice, resource) }
            .associate { it.receiver to it.mode }
        assertEquals(ShareMode.READ, shares[ShareReceiver.WebIdReceiver(bob)])
        assertEquals(ShareMode.WRITE, shares[ShareReceiver.WebIdReceiver(carol)])
    }

    @Test
    fun `each change starts with the present rules of the server`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)
        runBlocking {
            backend.revoke(alice, container, ShareReceiver.WebIdReceiver(bob), isContainer = true)
            backend.ensureOwnerOnly(alice, container, isContainer = true)
            backend.reclaimOwnerControl(alice, container, isContainer = true)
        }
        assertEquals(emptyList(), pod.readsFromCache)
        assertTrue(pod.putLog.drop(1).all { (_, ifMatch) -> ifMatch != null }, pod.putLog.toString())

        runBlocking { backend.listAccess(alice, container) }
        assertTrue(pod.readsFromCache.isNotEmpty())
    }

    @Test
    fun `revoke removes the receiver but keeps the owner rule`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

        assertTrue(runBlocking { backend.listAccess(alice, resource) }.isEmpty())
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

        val shares = runBlocking { backend.listAccess(alice, resource) }
        assertEquals(1, shares.size)
        assertEquals(ShareReceiver.WebIdReceiver(carol), shares.single().receiver)
    }

    @Test
    fun `a 412 on the ACL write is retried and the grant still lands`() {
        pod.failNextPutWith412 = true
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))

        assertEquals(1, runBlocking { backend.listAccess(alice, resource) }.size)
        assertTrue(pod.putLog.size >= 2, "the write should have been retried after the 412")
    }

    @Test
    fun `a server with weak ETags gets the same rules`() {
        pod.hasWeakETags = true
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(carol), container = true)
        val child = "${container}note-x"

        grant(child, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))
        assertEquals(
            mapOf<ShareReceiver, ShareMode>(
                ShareReceiver.WebIdReceiver(bob) to ShareMode.WRITE,
                ShareReceiver.WebIdReceiver(carol) to ShareMode.READ,
            ),
            runBlocking { backend.listAccess(alice, child) }.associate { it.receiver to it.mode },
        )

        grant(child, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        assertEquals(setOf(ACL.READ), aclOf(child).getAuthorizations().forAgent(bob)!!.modes)

        runBlocking { backend.revoke(alice, child, ShareReceiver.WebIdReceiver(bob), isContainer = false) }
        runBlocking { backend.revoke(alice, child, ShareReceiver.WebIdReceiver(carol), isContainer = false) }
        assertTrue(runBlocking { backend.listAccess(alice, child) }.isEmpty())
        assertEquals(1, aclOf(child).getAuthorizations().size, "only the rule of the owner stays")
    }

    @Test
    fun `an ACL that the server cannot give stays as it is`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        val puts = pod.putLog.size

        mapOf(503 to SolidErrorCode.SERVER_ERROR, 403 to SolidErrorCode.FORBIDDEN).forEach { (status, code) ->
            pod.refused[pod.aclUriFor(resource)] = status
            val grant = assertFailsWith<SolidResultException> { grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(carol)) }
            assertEquals(code, grant.error.code)
            val list = assertFailsWith<SolidResultException> { runBlocking { backend.listAccess(alice, resource) } }
            assertEquals(code, list.error.code)
        }
        assertEquals(puts, pod.putLog.size)
    }

    private fun writeRule(res: String, name: String, vararg values: Pair<String, String>) {
        val acl = pod.aclUriFor(res)
        val rule = (values.toList() + (RDF.TYPE to ACL.AUTHORIZATION)).joinToString("\n") { (predicate, value) -> "<$acl#$name> <$predicate> <$value> ." }
        val before = runCatching { pod.textOf(acl) }.getOrDefault("")
        runBlocking { pod.putRaw(alice, acl, "application/n-triples", "$before\n$rule".encodeToByteArray(), null, null) }
    }

    private fun access(res: String) = runBlocking { backend.listAccess(alice, res) }.associate { (it.receiver as ShareReceiver.WebIdReceiver).webId to it.mode }

    private fun writeOwnerRule(res: String) =
        writeRule(res, "me", ACL.ACCESS_TO to res, ACL.AGENT to alice, ACL.MODE to ACL.READ, ACL.MODE to ACL.WRITE, ACL.MODE to ACL.CONTROL)

    @Test
    fun `a new level for one person keeps the other people of the same rule`() {
        writeOwnerRule(resource)
        writeRule(resource, "readers", ACL.ACCESS_TO to resource, ACL.AGENT to bob, ACL.AGENT to carol, ACL.MODE to ACL.READ)

        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))

        assertEquals(mapOf(bob to ShareMode.WRITE, carol to ShareMode.READ), access(resource))
    }

    @Test
    fun `a second owner is in the list and keeps the access`() {
        writeRule(
            resource, "owners", ACL.ACCESS_TO to resource, ACL.AGENT to alice, ACL.AGENT to bob,
            ACL.MODE to ACL.READ, ACL.MODE to ACL.WRITE, ACL.MODE to ACL.CONTROL,
        )
        assertEquals(mapOf(bob to ShareMode.WRITE), access(resource))

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(carol))
        assertEquals(mapOf(bob to ShareMode.WRITE, carol to ShareMode.READ), access(resource))

        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }
        assertEquals(mapOf(carol to ShareMode.READ), access(resource))
    }

    @Test
    fun `a private resource has no second owner`() {
        writeRule(
            resource, "owners", ACL.ACCESS_TO to resource, ACL.AGENT to alice, ACL.AGENT to bob,
            ACL.MODE to ACL.READ, ACL.MODE to ACL.WRITE, ACL.MODE to ACL.CONTROL,
        )
        pod.failNextPutWith412 = true

        runBlocking { backend.ensureOwnerOnly(alice, resource, isContainer = false) }

        assertEquals(listOf(listOf(alice)), aclOf(resource).getAuthorizations().map { it.agents })
    }

    @Test
    fun `only the nearest ACL gives rules to a member`() {
        val root = "https://alice.pod/"
        val notes = "https://alice.pod/notes/"
        writeRule(root, "all", ACL.ACCESS_TO to root, ACL.DEFAULT to root, ACL.AGENT to carol, ACL.MODE to ACL.READ)
        assertEquals(mapOf(carol to ShareMode.READ), access(resource))

        writeOwnerRule(notes)
        writeRule(notes, "other", ACL.DEFAULT to root, ACL.AGENT to carol, ACL.MODE to ACL.READ)
        assertEquals(emptyMap(), access(resource), "the ACL of the container has no rule for its members")

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        assertEquals(mapOf(bob to ShareMode.READ), access(resource))
    }

    @Test
    fun `an ACL of the container that the server cannot give stops the change`() {
        val notes = "https://alice.pod/notes/"
        writeRule(notes, "all", ACL.ACCESS_TO to notes, ACL.DEFAULT to notes, ACL.AGENT to carol, ACL.MODE to ACL.READ)
        val puts = pod.putLog.size

        listOf(pod.aclUriFor(notes) to 503, pod.aclUriFor(notes) to 403, notes to 503).forEach { (address, status) ->
            pod.refused[address] = status
            assertFailsWith<SolidResultException>("$address $status") { grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob)) }
            assertFailsWith<SolidResultException>("$address $status") { access(resource) }
            pod.refused.clear()
        }
        assertEquals(puts, pod.putLog.size)

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        assertEquals(mapOf(bob to ShareMode.READ, carol to ShareMode.READ), access(resource))
    }

    @Test
    fun `a container that belongs to a different person gives no rules`() {
        listOf("https://alice.pod/notes/", "https://alice.pod/").forEach { pod.refused[it] = 403 }

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))

        assertEquals(mapOf(bob to ShareMode.READ), access(resource))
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
