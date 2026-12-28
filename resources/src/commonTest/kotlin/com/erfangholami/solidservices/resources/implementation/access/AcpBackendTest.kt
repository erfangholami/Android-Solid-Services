package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResultException
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.ACP
import com.erfangholami.solidservices.core.vocab.RDF
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
    fun `each change starts with the present rules of the server`() {
        grant(container, ShareMode.READ, ShareReceiver.WebIdReceiver(bob), container = true)
        runBlocking {
            backend.revoke(alice, container, ShareReceiver.WebIdReceiver(bob), isContainer = true)
            backend.ensureOwnerOnly(alice, container, isContainer = true)
            backend.reclaimOwnerControl(alice, container, isContainer = true)
        }
        assertEquals(emptyList(), pod.readsFromCache - container)
        assertTrue(pod.putLog.drop(1).all { (_, ifMatch) -> ifMatch != null }, pod.putLog.toString())

        runBlocking { backend.listAccess(alice, container) }
        assertTrue(pod.readsFromCache.isNotEmpty())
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
    fun `an ACR that the server cannot give stays as it is`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        val puts = pod.putLog.size

        mapOf(503 to SolidErrorCode.SERVER_ERROR, 403 to SolidErrorCode.FORBIDDEN).forEach { (status, code) ->
            pod.refused[pod.aclUriFor(resource)] = status
            val grant = assertFailsWith<SolidResultException> { grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(carol)) }
            assertEquals(code, grant.error.code)
            val list = assertFailsWith<SolidResultException> { shares(resource) }
            assertEquals(code, list.error.code, "an unknown list of shares is not an empty one")
        }
        assertEquals(puts, pod.putLog.size)

        pod.refused.clear()
        assertEquals(ShareReceiver.WebIdReceiver(bob), shares(resource).single().receiver)
    }

    @Test
    fun `a server with weak ETags gets the same policies`() {
        pod.hasWeakETags = true
        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        assertEquals(ShareMode.READ, shares(resource).single().mode)

        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }
        assertTrue(shares(resource).isEmpty())
    }

    private fun rulesOfAnotherApp(vararg rules: String) {
        val acr = pod.aclUriFor(resource)
        val text = (rules.toList() + owner).joinToString("\n").lines().filter { it.isNotBlank() }.joinToString("\n") { rule ->
            val (subject, predicate, value) = rule.trim().split(" ")
            "<$acr#$subject> <${term(predicate)}> <${if (value.startsWith("#")) acr + value else term(value)}> ."
        }.replace("<$acr#acr>", "<$acr>")
        runBlocking { pod.putRaw(alice, acr, "application/n-triples", text.encodeToByteArray(), null, null) }
    }

    private fun term(name: String): String = when {
        name == "alice" -> alice
        name == "bob" -> bob
        name == "carol" -> carol
        name in setOf("Read", "Write", "Control") -> "http://www.w3.org/ns/auth/acl#$name"
        else -> "http://www.w3.org/ns/solid/acp#$name"
    }

    private val owner = """
        acr accessControl #ac
        ac apply #owner
        owner allow Read
        owner allow Write
        owner allow Control
        owner allOf #m-owner
        m-owner agent alice
    """

    private fun revokeBob() =
        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(bob), isContainer = false) }

    private fun modesOf(webId: String) = shares(resource).filter { it.receiver == ShareReceiver.WebIdReceiver(webId) }.map { it.mode }

    private fun rules() = acrQuadsOf(resource).map {
        listOf(it.subject, it.predicate, it.`object`).joinToString(" ") { term -> term.substringAfterLast('#') }
    }

    @Test
    fun `a matcher for two people loses only one of them`() {
        rulesOfAnotherApp("ac apply #read\n read allow Read\n read allOf #m\n m agent bob\n m agent carol")
        assertEquals(listOf(ShareMode.READ), modesOf(bob))

        revokeBob()

        assertEquals(emptyList(), modesOf(bob))
        assertEquals(listOf(ShareMode.READ), modesOf(carol))
        assertTrue("ac apply owner" in rules(), "the owner keeps the control")

        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(carol))
        assertEquals(listOf(ShareMode.WRITE), modesOf(carol))
        assertFalse("read allow Read" in rules(), "the old rule had only one person")
        assertTrue("ac apply owner" in rules())
    }

    @Test
    fun `an access control with more than one policy keeps the others`() {
        rulesOfAnotherApp(
            "ac apply #p-bob\n p-bob allow Read\n p-bob allOf #m-bob\n m-bob agent bob",
            "ac apply #p-carol\n p-carol allow Write\n p-carol allOf #m-carol\n m-carol agent carol",
        )
        revokeBob()

        assertEquals(emptyList(), modesOf(bob))
        assertEquals(listOf(ShareMode.WRITE), modesOf(carol))
        assertTrue("ac apply owner" in rules(), "the owner keeps the control")
        assertFalse(rules().any { "bob" in it }, rules().toString())
    }

    @Test
    fun `a policy for one of two people keeps the other one`() {
        rulesOfAnotherApp(
            "ac apply #any\n any allow Read\n any anyOf #m-bob\n any anyOf #m-carol\n m-bob agent bob\n m-carol agent carol",
        )
        assertEquals(listOf(ShareMode.READ), modesOf(bob))

        revokeBob()

        assertEquals(emptyList(), modesOf(bob))
        assertEquals(listOf(ShareMode.READ), modesOf(carol))
        assertEquals(1, rules().count { it.startsWith("any anyOf") })
    }

    @Test
    fun `the end of the last person ends a policy with a second condition`() {
        rulesOfAnotherApp("ac apply #any\n any allow Read\n any anyOf #m-bob\n any allOf #m-app\n m-bob agent bob\n m-app client carol")

        revokeBob()

        assertFalse(rules().any { it.startsWith("any ") || it.startsWith("m-bob ") }, "without the person, the policy is for each user of the app")
    }

    @Test
    fun `a revoke keeps a rule against this person`() {
        rulesOfAnotherApp(
            "ac apply #all\n all allow Read\n all allOf #m-all\n m-all agent PublicAgent\n all noneOf #m-bob\n m-bob agent bob",
            "ac apply #no\n no deny Write\n no allow Read\n no allOf #m-no\n m-no agent bob",
        )
        revokeBob()

        val rules = rules()
        assertTrue("all noneOf m-bob" in rules && "m-bob agent me" in rules, rules.toString())
        assertTrue("no deny Write" in rules && "no allOf m-no" in rules && "m-no agent me" in rules, rules.toString())
        assertFalse("no allow Read" in rules)

        grant(resource, ShareMode.WRITE, ShareReceiver.WebIdReceiver(bob))
        assertFalse(rules().any { it.startsWith("no ") }, "a rule against the person makes the share useless")
    }

    @Test
    fun `the list has only people and the public`() {
        rulesOfAnotherApp(
            "ac apply #creator\n creator allow Write\n creator allOf #m-creator\n m-creator agent CreatorAgent\n m-creator agent OwnerAgent",
            "ac apply #users\n users allow Read\n users allOf #m-users\n m-users agent AuthenticatedAgent",
            "unused apply #p-bob\n p-bob allow Read\n p-bob allOf #m-bob\n m-bob agent bob",
        )
        assertEquals(emptyList(), shares(resource))
    }

    @Test
    fun `the list has no mode that a policy denies`() {
        rulesOfAnotherApp(
            "ac apply #p-bob\n p-bob allow Read\n p-bob allow Write\n p-bob allOf #m-bob\n m-bob agent bob",
            "ac apply #no\n no deny Write\n no allOf #m-no\n m-no agent PublicAgent",
        )
        assertEquals(listOf(ShareMode.READ), modesOf(bob))

        rulesOfAnotherApp(
            "ac apply #p-bob\n p-bob allow Read\n p-bob allow Write\n p-bob allOf #m-bob\n m-bob agent bob",
            "ac apply #no\n no deny Write\n no allOf #m-no\n m-no client carol",
        )
        assertEquals(listOf(ShareMode.WRITE), modesOf(bob), "the policy is only about one app")
    }

    @Test
    fun `a second app that changes the ACR at the same time gives a new attempt`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        pod.failNextPutWith412 = true

        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(carol))

        assertEquals(setOf(bob, carol), shares(resource).map { (it.receiver as ShareReceiver.WebIdReceiver).webId }.toSet())
    }

    @Test
    fun `a revoke without a rule for the person writes nothing`() {
        grant(resource, ShareMode.READ, ShareReceiver.WebIdReceiver(bob))
        val puts = pod.putLog.size

        runBlocking { backend.revoke(alice, resource, ShareReceiver.WebIdReceiver(carol), isContainer = false) }

        assertEquals(puts, pod.putLog.size)
    }

    @Test
    fun `a policy for the owner counts only when the document uses it`() {
        val acr = pod.aclUriFor(resource)
        val unused = listOf("Read", "Write", "Control").joinToString("\n") { "<$acr#p> <${ACP.ALLOW}> <${term(it)}> ." } +
            "\n<$acr#p> <${ACP.ALL_OF}> <$acr#m> .\n<$acr#m> <${ACP.AGENT}> <$alice> .\n<$acr#m> <${RDF.TYPE}> <${ACP.MATCHER}> ."
        runBlocking { pod.putRaw(alice, acr, "application/n-triples", unused.encodeToByteArray(), null, null) }

        runBlocking { backend.reclaimOwnerControl(alice, resource, isContainer = false) }

        assertTrue(acrQuadsOf(resource).any { it.predicate == ACP.ACCESS_CONTROL && it.subject == acr })
    }

    @Test
    fun `grant rejects a group receiver on ACP and writes nothing`() {
        assertUnsupported {
            grant(resource, ShareMode.READ, ShareReceiver.GroupReceiver("https://alice.pod/groups/friends#this"))
        }
        assertTrue(pod.putLog.isEmpty(), "no ACR may be written for a rejected group grant")
    }
}
