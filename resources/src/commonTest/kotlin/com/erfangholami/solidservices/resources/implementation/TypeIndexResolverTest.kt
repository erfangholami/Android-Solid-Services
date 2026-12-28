package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.core.vocab.Schema
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.core.vocab.VCARD
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.testing.FakeSolidResourceManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TypeIndexResolverTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val profileDoc = "https://alice.pod/profile/card"
    private val storage = "https://alice.pod/"
    private val indexUri = "https://alice.pod/settings/privateTypeIndex.ttl"

    private val bookUri = "https://alice.pod/contacts/b1/index.ttl"
    private val ticketsContainer = "https://alice.pod/tickets/"

    private class VersionedIndexPod(
        private val webId: String,
        private val profileDoc: String,
        private val indexUri: String,
        private val profileQuads: List<RdfQuad>,
        initialIndexQuads: List<RdfQuad> = emptyList(),
    ) : SolidResourceManager {
        private var version = 1
        private var indexQuads: List<RdfQuad> = initialIndexQuads
        var updateCount = 0
            private set
        var lastIfMatch: String? = null
            private set
        var beforeUpdate: (() -> Unit)? = null

        fun index(): PrivateTypeIndex =
            PrivateTypeIndex(indexUri, "application/ld+json", indexQuads.toList(), null)

        fun concurrentRegistration(forClass: String, containerUri: String) {
            version++
            val subject = "$indexUri#other-app"
            indexQuads = indexQuads + listOf(
                RdfQuad(subject, RDF.TYPE, Solid.TYPE_REGISTRATION, null, null),
                RdfQuad(subject, Solid.FOR_CLASS, forClass, null, null),
                RdfQuad(subject, Solid.INSTANCE_CONTAINER, containerUri, null, null),
            )
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Resource> read(
            webId: String,
            resource: String,
            clazz: ResourceClass<T>,
        ): SolidResult<T> = when (resource) {
            this.webId, profileDoc -> SolidResult.Success(WebId(resource, profileQuads) as T)
            else -> {
                val headers = SolidHeaders(mapOf("ETag" to listOf("\"$version\"")))
                SolidResult.Success(
                    PrivateTypeIndex(resource, "application/ld+json", indexQuads.toList(), headers) as T
                )
            }
        }

        override suspend fun <T : Resource> update(
            webId: String,
            newResource: T,
            ifMatch: String?,
            ifUnmodifiedSince: String?,
        ): SolidResult<T> {
            beforeUpdate?.invoke()
            updateCount++
            lastIfMatch = ifMatch
            if (ifMatch != null && ifMatch != version.toString()) {
                return SolidResult.Failure(SolidError.fromHttp(412, "precondition failed"))
            }
            version++
            indexQuads = (newResource as SolidRDFResource).getAllQuads()
            return SolidResult.Success(newResource)
        }

        override suspend fun <T : Resource> create(webId: String, resource: T) = notImpl<T>()
        override suspend fun delete(webId: String, resourceUri: String, ifMatch: String?) = notImpl<Boolean>()
        override suspend fun <T : Resource> delete(webId: String, resource: T) = notImpl<T>()
        override suspend fun head(webId: String, uri: String) = SolidResult.Success(SolidMetadata.EMPTY)
        override suspend fun headPublic(uri: String) = notImpl<SolidMetadata>()
        override suspend fun <T : Resource> readPublic(uri: String, clazz: ResourceClass<T>) = notImpl<T>()
        override suspend fun patch(webId: String, uri: String, patch: N3Patch, ifMatch: String?) =
            SolidResult.Success(Unit)

        override suspend fun patchRaw(webId: String, uri: String, n3Body: String, ifMatch: String?) = notImpl<Unit>()
        override suspend fun putRaw(
            webId: String,
            uri: String,
            contentType: String,
            body: ByteArray,
            ifMatch: String?,
            linkHeader: String?,
        ) = notImpl<Unit>()

        override suspend fun post(
            webId: String,
            uri: String,
            contentType: String,
            body: ByteArray,
            additionalHeaders: Map<String, String>,
        ) = notImpl<String?>()

        override suspend fun <T : Resource> createInContainer(
            webId: String,
            containerUri: String,
            resource: T,
        ) = notImpl<String?>()

        private fun <T> notImpl(): SolidResult<T> =
            SolidResult.Failure(SolidError.fromThrowable(NotImplementedError("not exercised")))
    }

    private fun linkedProfile() = listOf(
        RdfQuad(webId, PIM.STORAGE, storage, null, null),
        RdfQuad(webId, FOAF.IS_PRIMARY_TOPIC_OF, profileDoc, null, null),
        RdfQuad(webId, Solid.PRIVATE_TYPE_INDEX, indexUri, null, null),
    )

    @Test
    fun `a registration racing another app's keeps both instead of clobbering it`() = runBlocking<Unit> {
        val pod = VersionedIndexPod(webId, profileDoc, indexUri, linkedProfile())
        pod.beforeUpdate = {
            pod.beforeUpdate = null
            pod.concurrentRegistration(Schema.TICKET, ticketsContainer)
        }

        TypeIndexResolver.addInstance(pod, webId, VCARD.ADDRESS_BOOK, bookUri, isPrivate = true)

        assertNotNull(pod.lastIfMatch, "the update must carry an If-Match precondition")
        assertEquals(2, pod.updateCount, "the 412 must be retried, not surfaced")

        val index = pod.index()
        assertTrue(
            bookUri in index.getInstances(VCARD.ADDRESS_BOOK),
            "our address book is registered",
        )
        assertTrue(
            ticketsContainer in index.getInstanceContainers(Schema.TICKET),
            "the other app's registration survived — a blind write would have dropped it",
        )
    }

    @Test
    fun `re-registering an already-registered instance writes nothing`() = runBlocking<Unit> {
        val pod = VersionedIndexPod(webId, profileDoc, indexUri, linkedProfile())
        TypeIndexResolver.addInstance(pod, webId, VCARD.ADDRESS_BOOK, bookUri, isPrivate = true)
        assertEquals(1, pod.updateCount)

        TypeIndexResolver.addInstance(pod, webId, VCARD.ADDRESS_BOOK, bookUri, isPrivate = true)

        assertEquals(1, pod.updateCount, "the redundant registration is a no-op")
        assertEquals(listOf(bookUri), pod.index().getInstances(VCARD.ADDRESS_BOOK))
    }

    @Test
    fun `removing an unregistered resource writes nothing`() = runBlocking<Unit> {
        val pod = VersionedIndexPod(webId, profileDoc, indexUri, linkedProfile())

        TypeIndexResolver.removeResource(pod, webId, bookUri)

        assertEquals(0, pod.updateCount)
    }

    @Test
    fun `bootstrapping tolerates another app creating the index first`() {
        val profileQuads = listOf(
            RdfQuad(webId, PIM.STORAGE, storage, null, null),
            RdfQuad(webId, FOAF.IS_PRIMARY_TOPIC_OF, profileDoc, null, null),
        )
        val rm = FakeSolidResourceManager().apply {
            onRead = { uri ->
                when (uri) {
                    webId, profileDoc -> SolidResult.Success(WebId(uri, profileQuads))
                    else -> SolidResult.Success(PrivateTypeIndex(uri, "application/ld+json", null, null))
                }
            }
            onCreate = { SolidResult.Failure(SolidError.fromHttp(409, "Resource already exists")) }
        }

        val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertNotNull(index)
    }

    @Test
    fun `bootstrapping the private type index registers the link via PATCH not a full-document PUT`() {
        val profileQuads = listOf(
            RdfQuad(webId, PIM.STORAGE, storage, null, null),
            RdfQuad(webId, FOAF.IS_PRIMARY_TOPIC_OF, profileDoc, null, null),
        )
        val patched = mutableListOf<Pair<String, N3Patch>>()
        var updateCalled = false

        val rm = FakeSolidResourceManager().apply {
            onRead = { uri ->
                when (uri) {
                    webId, profileDoc -> SolidResult.Success(WebId(uri, profileQuads))
                    else -> SolidResult.Success(PrivateTypeIndex(uri, "application/ld+json", null, null))
                }
            }
            onHead = { SolidResult.Success(SolidMetadata.EMPTY) }
            onCreate = { SolidResult.Success(it) }
            onPatch = { uri, patch -> patched += uri to patch; SolidResult.Success(Unit) }
            onUpdate = { updateCalled = true; SolidResult.Success(it) }
        }

        runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertFalse(updateCalled, "the profile must not be overwritten with a full-document PUT")
        assertEquals(1, patched.size, "the link is registered with exactly one PATCH")
        val (target, patch) = patched.single()
        assertEquals(profileDoc, target, "the PATCH targets the profile document")
        assertTrue(
            patch.toN3String().contains(Solid.PRIVATE_TYPE_INDEX),
            "the PATCH inserts the solid:privateTypeIndex triple",
        )
    }

    private fun podWithLink(
        link: String?,
        preferences: Pair<String, SolidResult<WebId>>? = null,
    ): Pair<FakeSolidResourceManager, MutableList<String>> {
        val quads = listOf(RdfQuad(webId, PIM.STORAGE, storage), RdfQuad(webId, FOAF.IS_PRIMARY_TOPIC_OF, profileDoc)) +
            listOfNotNull(
                link?.let { RdfQuad(webId, Solid.PRIVATE_TYPE_INDEX, it) },
                preferences?.let { RdfQuad(webId, PIM.PREFERENCES_FILE, it.first) },
            )
        val steps = mutableListOf<String>()
        val rm = FakeSolidResourceManager().apply {
            onRead = { uri ->
                when (uri) {
                    webId, profileDoc -> SolidResult.Success(WebId(uri, quads))
                    preferences?.first -> preferences.second
                    else -> SolidResult.Success(PrivateTypeIndex(uri, "application/ld+json", null, null))
                }
            }
            onHead = { SolidResult.Failure(SolidError.fromHttp(if ("//" in it.substringAfter("://")) 401 else 404)) }
            onCreate = { steps += it.getIdentifier(); SolidResult.Success(it) }
            onPatch = { _, patch -> steps += patch.toSparqlUpdate(); SolidResult.Success(Unit) }
        }
        return rm to steps
    }

    @Test
    fun `a new type index is one segment below the storage and exists before the profile links to it`() {
        val (rm, steps) = podWithLink(link = null)

        val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertEquals("https://alice.pod/settings/privateTypeIndex", index.getIdentifier())
        assertEquals(index.getIdentifier(), steps[steps.size - 2])
        assertTrue("<https://alice.pod/settings/privateTypeIndex>" in steps.last(), steps.last())
    }

    private val preferencesFile = "https://alice.pod/settings/prefs.ttl"

    @Test
    fun `the private type index can have its link in the preferences file`() {
        val linked = WebId(preferencesFile, listOf(RdfQuad(webId, Solid.PRIVATE_TYPE_INDEX, indexUri)))
        val (rm, steps) = podWithLink(link = null, preferences = preferencesFile to SolidResult.Success(linked))

        val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertEquals(indexUri, index.getIdentifier())
        assertEquals(emptyList<String>(), steps)
    }

    @Test
    fun `a preferences file that does not answer leads to no second type index`() {
        for (error in listOf(SolidError.Network(), SolidError.fromHttp(503), SolidError.fromHttp(401))) {
            val (rm, steps) = podWithLink(link = null, preferences = preferencesFile to SolidResult.Failure(error))

            val result = runBlocking { solidCatching { TypeIndexResolver.getPrivateTypeIndex(rm, webId) } }

            assertEquals(error.code, result.errorOrNull()?.code)
            assertEquals(emptyList<String>(), steps)
        }
    }

    @Test
    fun `a dead link to a preferences file does not stop a new type index`() {
        val dead = listOf(
            preferencesFile to SolidResult.Failure(SolidError.fromHttp(404)),
            "https://old.example/settings/prefs.ttl" to SolidResult.Failure(SolidError.Network()),
        )
        for (preferences in dead) {
            val (rm, _) = podWithLink(link = null, preferences = preferences)

            val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

            assertEquals("https://alice.pod/settings/privateTypeIndex", index.getIdentifier())
        }
    }

    @Test
    fun `the broken link that version 0-8 wrote is replaced`() {
        val broken = "https://alice.pod//settings/privateTypeIndex"
        val (rm, steps) = podWithLink(broken)

        val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertEquals("https://alice.pod/settings/privateTypeIndex", index.getIdentifier())
        assertTrue(steps.last().substringAfter("DELETE DATA").substringBefore("INSERT DATA").contains("<$broken>"), steps.last())
    }

    @Test
    fun `a server that does not answer does not replace a link with an empty segment`() {
        val (rm, steps) = podWithLink("https://alice.pod//settings/privateTypeIndex")

        for (error in listOf(SolidError.Network(), SolidError.fromHttp(503), SolidError.NotAuthenticated())) {
            rm.onHead = { if ("//" in it.substringAfter("://")) SolidResult.Failure(error) else SolidResult.Success(SolidMetadata.EMPTY) }
            val result = runBlocking { solidCatching { TypeIndexResolver.getPrivateTypeIndex(rm, webId) } }
            assertEquals(error.code, result.errorOrNull()?.code)
        }

        assertEquals(emptyList<String>(), steps)
    }

    @Test
    fun `a link with an empty segment stays when the server knows the document`() {
        val (rm, steps) = podWithLink("https://alice.pod//settings/privateTypeIndex")
        rm.onHead = { SolidResult.Success(SolidMetadata.EMPTY) }

        val index = runBlocking { TypeIndexResolver.getPrivateTypeIndex(rm, webId) }

        assertEquals("https://alice.pod//settings/privateTypeIndex", index.getIdentifier())
        assertEquals(emptyList<String>(), steps)
    }
}
