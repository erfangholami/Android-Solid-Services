package com.erfangholami.androidsolidservices.api.sharing

import com.erfangholami.androidsolidservices.api.notifications.implementation.NotificationsManagerImplementation
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.sharing.implementation.SharingManagerHelper
import com.erfangholami.androidsolidservices.api.sharing.implementation.SharingManagerImplementation
import com.erfangholami.androidsolidservices.api.testing.readNTriples
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.model.access.SolidACLResource
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.model.resource.Resource
import com.erfangholami.androidsolidservices.shared.model.resource.ResourceClass
import com.erfangholami.androidsolidservices.shared.model.resource.SolidMetadata
import com.erfangholami.androidsolidservices.shared.model.resource.type
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotification
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareNotificationType
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver
import com.erfangholami.androidsolidservices.shared.rdf.patch.N3Patch
import com.erfangholami.androidsolidservices.shared.rdf.sharing.GivenSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.rdf.sharing.ReceivedSharesIndexRDF
import com.erfangholami.androidsolidservices.shared.result.SolidError
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.vocab.PIM
import com.erfangholami.androidsolidservices.shared.vocab.Schema
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TypedShareEngineTest {

    private val alice = "https://alice.pod/profile/card#me"
    private val bobWebId = "https://bob.pod/profile/card#me"
    private val bob = ShareReceiver.WebIdReceiver(bobWebId)
    private val podRoot = "https://alice.pod/"
    private val container = "https://alice.pod/tickets/u1/"
    private val artifact = "https://alice.pod/tickets/u1/artifact.pkpass"

    private lateinit var pod: PatchApplyingSharingPod

    @BeforeTest
    fun setUp() {
        SharingManagerImplementation.resetForTest()
        SharingManagerHelper.resetForTest()
        NotificationsManagerImplementation.resetForTest()
        pod = PatchApplyingSharingPod(alice, podRoot)
    }

    private fun manager() = SharingManagerImplementation.getInstance(pod)

    @Test
    fun `createShare records the entity type and title on the given index`() = runBlocking<Unit> {
        manager().createShare(
            alice, container, ShareMode.READ, bob,
            notifyReceiver = false,
            resourceType = Schema.TICKET,
            resourceName = "Coldplay — Music of the Spheres",
        ).getOrThrow()

        val stored = manager().getStoredGivenShares(alice).getOrThrow().single()
        assertEquals(Schema.TICKET, stored.resourceType)
        assertEquals("Coldplay — Music of the Spheres", stored.resourceName)
        assertEquals(ShareMode.READ, stored.mode)
    }

    @Test
    fun `an untyped re-grant never strips the stored typing`() = runBlocking<Unit> {
        manager().createShare(
            alice, container, ShareMode.READ, bob,
            notifyReceiver = false,
            resourceType = Schema.TICKET,
            resourceName = "Coldplay",
        ).getOrThrow()

        manager().createShare(
            alice, container, ShareMode.WRITE, bob, notifyReceiver = false,
        ).getOrThrow()

        val stored = manager().getStoredGivenShares(alice).getOrThrow().single()
        assertEquals(ShareMode.WRITE, stored.mode)
        assertEquals(Schema.TICKET, stored.resourceType)
        assertEquals("Coldplay", stored.resourceName)
    }

    @Test
    fun `updateShare refreshes the stored title in place`() = runBlocking<Unit> {
        manager().createShare(
            alice, container, ShareMode.READ, bob,
            notifyReceiver = false,
            resourceType = Schema.TICKET,
            resourceName = "Old title",
        ).getOrThrow()

        manager().updateShare(
            alice, container, ShareMode.READ, bob,
            resourceType = Schema.TICKET,
            resourceName = "New title",
        ).getOrThrow()

        val stored = manager().getStoredGivenShares(alice).getOrThrow().single()
        assertEquals("New title", stored.resourceName)
        assertEquals(Schema.TICKET, stored.resourceType)
    }

    @Test
    fun `revokeShare leaves no orphaned typed-share triples behind`() = runBlocking<Unit> {
        manager().createShare(
            alice, artifact, ShareMode.READ, ShareReceiver.Public,
            notifyReceiver = false,
            resourceType = Schema.TICKET,
            resourceName = "Coldplay",
        ).getOrThrow()

        manager().revokeShare(alice, artifact, ShareReceiver.Public).getOrThrow()

        assertTrue(manager().getStoredGivenShares(alice).getOrThrow().isEmpty())
        assertTrue(
            pod.quadsOf("${podRoot}solidshare/shares/given_shares.ttl")
                .none { it.subject.contains("#share-") },
            "revoke must delete every triple of the share node",
        )
    }

    @Test
    fun `refresh returns the typed index rows not the bare ACL grants`() = runBlocking<Unit> {
        manager().createShare(
            alice, container, ShareMode.READ, bob,
            notifyReceiver = false, resourceType = Schema.TICKET, resourceName = "Coldplay",
        ).getOrThrow()

        val refreshed = manager().refreshGivenShares(alice).getOrThrow().single()

        assertEquals(
            Schema.TICKET,
            refreshed.resourceType,
            "an ACL grant carries no entity type, so refresh must return the index row",
        )
        assertEquals("Coldplay", refreshed.resourceName)
        assertNotNull(refreshed.createdAt, "the record's creation time must survive a refresh too")
    }

    @Test
    fun `purging a deleted container drops its rows and every row beneath it`() = runBlocking<Unit> {
        manager().createShare(
            alice, container, ShareMode.READ, bob,
            notifyReceiver = false, resourceType = Schema.TICKET, resourceName = "Coldplay",
        ).getOrThrow()
        manager().createShare(
            alice, artifact, ShareMode.READ, ShareReceiver.Public, notifyReceiver = false,
        ).getOrThrow()
        val unrelated = "https://alice.pod/notes/n1"
        manager().createShare(alice, unrelated, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        pod.deleteEverythingUnder(container)
        val removed = manager().purgeGivenShares(alice, container).getOrThrow()

        assertEquals(
            setOf(container, artifact),
            removed.map { it.resourceUri }.toSet(),
        )
        assertEquals(
            listOf(unrelated),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `purging a file leaves sibling rows alone`() = runBlocking<Unit> {
        val file = "https://alice.pod/notes/n1"
        val sibling = "https://alice.pod/notes/n2"
        manager().createShare(alice, file, ShareMode.READ, bob, notifyReceiver = false).getOrThrow()
        manager().createShare(alice, sibling, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        manager().purgeGivenShares(alice, file).getOrThrow()

        assertEquals(
            listOf(sibling),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `revoking a share whose resource is gone still clears the stale row`() = runBlocking<Unit> {
        manager().createShare(alice, container, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()
        pod.deleteEverythingUnder(container)

        manager().revokeShare(alice, container, bob).getOrThrow()

        assertTrue(manager().getStoredGivenShares(alice).getOrThrow().isEmpty())
    }

    @Test
    fun `refresh prunes the rows of a resource the pod no longer has`() = runBlocking<Unit> {
        val surviving = "https://alice.pod/notes/n1"
        manager().createShare(alice, container, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()
        manager().createShare(alice, surviving, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        pod.deleteEverythingUnder(container)
        manager().refreshGivenShares(alice).getOrThrow()

        assertEquals(
            listOf(surviving),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `rebuild drops the rows of a resource the pod no longer has`() = runBlocking<Unit> {
        val surviving = "https://alice.pod/notes/n1"
        manager().createShare(alice, container, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()
        manager().createShare(alice, surviving, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        pod.deleteEverythingUnder(container)
        manager().rebuildGivenIndex(alice).getOrThrow()

        assertEquals(
            listOf(surviving),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `rebuild keeps the rows of a resource that only fails transiently`() = runBlocking<Unit> {
        manager().createShare(alice, container, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        pod.failHeadFor += container
        manager().rebuildGivenIndex(alice).getOrThrow()

        assertEquals(
            listOf(container),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `a resource that only fails transiently keeps its rows`() = runBlocking<Unit> {
        manager().createShare(alice, container, ShareMode.READ, bob, notifyReceiver = false)
            .getOrThrow()

        pod.failHeadFor += container
        manager().refreshGivenShares(alice).getOrThrow()

        assertEquals(
            listOf(container),
            manager().getStoredGivenShares(alice).getOrThrow().map { it.resourceUri },
        )
    }

    @Test
    fun `syncReceivedShares carries the notification's type and name into the received index`() =
        runBlocking {
            val offered = ShareNotification(
                notificationUri = "https://alice.pod/inbox/offer1",
                type = ShareNotificationType.OFFER,
                ownerWebId = bobWebId,
                resourceUri = "https://bob.pod/tickets/u9/",
                mode = ShareMode.READ,
                summary = null,
                publishedAt = "2026-08-01T10:00:00Z",
                resourceType = Schema.TICKET,
                resourceName = "Bob's concert",
            )

            val rows = manager().syncReceivedShares(alice, listOf(offered)).getOrThrow()

            val row = rows.single()
            assertEquals(Schema.TICKET, row.resourceType)
            assertEquals("Bob's concert", row.resourceName)
            assertEquals(bobWebId, row.ownerWebId)
        }

    @Test
    fun `addReceivedShare stores the caller's entity hints`() = runBlocking<Unit> {
        val row = manager().addReceivedShare(
            alice, "https://bob.pod/tickets/u9/",
            ownerHint = bobWebId,
            resourceType = Schema.TICKET,
            resourceName = "Bob's concert",
        ).getOrThrow()

        assertEquals(Schema.TICKET, row?.resourceType)
        assertEquals("Bob's concert", row?.resourceName)
        val stored = manager().getStoredReceivedShares(alice).getOrThrow().single()
        assertEquals(Schema.TICKET, stored.resourceType)
        assertEquals("Bob's concert", stored.resourceName)
    }
}

/**
 * A sharing pod that actually applies N3 patches to the two share indexes, so typed-share
 * writes can be read back — the round-trip complement of [InMemorySharingPod], which fails
 * index patches on purpose.
 */
internal class PatchApplyingSharingPod(
    private val ownerWebId: String,
    private val podRoot: String,
) : SolidResourceManager {

    private class Doc(val body: ByteArray, val etag: String)

    private val acls = mutableMapOf<String, Doc>()
    private val docs = mutableMapOf<String, MutableList<RdfQuad>>()
    private var etagSeq = 0

    private val deletedPrefixes = mutableListOf<String>()

    /** URIs whose HEAD fails with a server error — a transient fault, not a deletion. */
    val failHeadFor: MutableSet<String> = mutableSetOf()

    private val givenIndexUri = "${podRoot}solidshare/shares/given_shares.ttl"
    private val receivedIndexUri = "${podRoot}solidshare/shares/received_shares.ttl"

    fun quadsOf(uri: String): List<RdfQuad> = docs[uri].orEmpty().toList()

    /** Removes [uri] and everything beneath it, the way deleting a container does. */
    fun deleteEverythingUnder(uri: String) {
        deletedPrefixes += uri
        acls.keys.filter { it.startsWith(uri) }.forEach { acls.remove(it) }
    }

    private fun isAcl(s: String) = s.endsWith(".acl")

    private fun isIndex(s: String) = s == givenIndexUri || s == receivedIndexUri

    private fun isDeleted(uri: String) = deletedPrefixes.any { uri.startsWith(it) }

    override suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> = when {
        uri in failHeadFor -> SolidResult.Failure(SolidError.fromHttp(500, "boom (test)"))

        isDeleted(uri) -> SolidResult.Failure(SolidError.fromHttp(404, "deleted: $uri"))

        isAcl(uri) ->
            acls[uri]?.let { SolidResult.Success(SolidMetadata.EMPTY.copy(etag = it.etag)) }
                ?: SolidResult.Failure(SolidError.fromHttp(404, "no ACL at $uri"))

        else -> SolidResult.Success(SolidMetadata.EMPTY.copy(aclUri = "$uri.acl"))
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> read(
        webId: String,
        resource: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = when {
        clazz.type == WebId::class && resource == ownerWebId ->
            SolidResult.Success(
                WebId(ownerWebId, listOf(RdfQuad(ownerWebId, PIM.STORAGE, podRoot))) as T,
            )

        clazz.type == SolidACLResource::class -> {
            val doc = acls[resource]
                ?: return SolidResult.Failure(SolidError.fromHttp(404, "no ACL: $resource"))
            val quads = readNTriples(doc.body.decodeToString(), resource)
            SolidResult.Success(
                SolidACLResource(
                    resource, quads, SolidHeaders(mapOf("ETag" to listOf(doc.etag))),
                ) as T,
            )
        }

        clazz.type == GivenSharesIndexRDF::class && resource == givenIndexUri ->
            SolidResult.Success(
                GivenSharesIndexRDF(resource, "application/ld+json", quadsOf(resource), null) as T,
            )

        clazz.type == ReceivedSharesIndexRDF::class && resource == receivedIndexUri ->
            SolidResult.Success(
                ReceivedSharesIndexRDF(resource, "application/ld+json", quadsOf(resource), null) as T,
            )

        else -> SolidResult.Failure(SolidError.fromHttp(404, "not served: $resource"))
    }

    override suspend fun patch(
        webId: String,
        uri: String,
        patch: N3Patch,
        ifMatch: String?,
    ): SolidResult<Unit> {
        if (!isIndex(uri)) return SolidResult.Success(Unit)
        val quads = docs.getOrPut(uri) { mutableListOf() }
        patch.deletes?.let { text ->
            readNTriples(text, uri).forEach { d ->
                quads.removeAll {
                    it.subject == d.subject && it.predicate == d.predicate && it.`object` == d.`object`
                }
            }
        }
        patch.inserts?.let { text -> quads += readNTriples(text, uri) }
        return SolidResult.Success(Unit)
    }

    override suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
    ): SolidResult<Unit> {
        etagSeq++
        acls[uri] = Doc(body, "etag-$etagSeq")
        return SolidResult.Success(Unit)
    }

    override suspend fun <T : Resource> create(webId: String, resource: T): SolidResult<T> =
        SolidResult.Success(resource)

    override suspend fun <T : Resource> update(
        webId: String,
        newResource: T,
        ifMatch: String?,
        ifUnmodifiedSince: String?,
    ): SolidResult<T> = SolidResult.Success(newResource)

    override suspend fun <T : Resource> readPublic(uri: String, clazz: ResourceClass<T>): SolidResult<T> =
        read("", uri, clazz)

    override suspend fun headPublic(uri: String): SolidResult<SolidMetadata> = head("", uri)

    override suspend fun patchRaw(
        webId: String,
        uri: String,
        n3Body: String,
        ifMatch: String?,
    ): SolidResult<Unit> = SolidResult.Success(Unit)

    override suspend fun delete(
        webId: String,
        resourceUri: String,
        ifMatch: String?,
    ): SolidResult<Boolean> = SolidResult.Success(true)

    override suspend fun <T : Resource> delete(webId: String, resource: T): SolidResult<T> =
        SolidResult.Success(resource)

    override suspend fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Map<String, String>,
    ): SolidResult<String?> = SolidResult.Success(null)

    override suspend fun <T : Resource> createInContainer(
        webId: String,
        containerUri: String,
        resource: T,
    ): SolidResult<String?> = SolidResult.Success(null)
}
