package com.erfangholami.solidservices.datamodule.implementation

import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.datamodule.DATA_MODULE_ROOT
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.testing.InMemoryPodResourceManager
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EntityCollectionTest {

    private class WidgetsIndex(id: String, quads: List<RdfQuad>? = null) :
        SolidRDFResource(id, "application/ld+json", quads, null)

    private val webId = "https://alice.pod/profile/card#me"
    private val storage = "https://alice.pod/"
    private val privateIndexUri = "https://alice.pod/settings/privateTypeIndex"
    private val publicIndexUri = "https://alice.pod/settings/publicTypeIndex"
    private val root = "${storage}${DATA_MODULE_ROOT}widgets/"
    private val widget = "https://example.org/Widget"

    private val spec = CollectionSpec(
        registeredTypeIri = widget,
        entityTypeIri = widget,
        rootSuffix = "${DATA_MODULE_ROOT}widgets/",
        entityDocumentName = "widget",
        entityFragment = "#this",
        indexDocumentName = "index",
        indexCodec = resourceClass<WidgetsIndex>(),
        newIndex = ::WidgetsIndex,
    )

    private lateinit var fake: InMemoryPodResourceManager
    private lateinit var collection: EntityCollection<WidgetsIndex>

    @BeforeTest
    fun setUp() {
        fake = inMemoryPod(webId, privateIndexUri, publicIndexUri, conflictOnExistingCreate = true)
        collection = EntityCollection(fake, spec)
    }

    private fun privateIndex() = fake.store[privateIndexUri] as PrivateTypeIndex

    @Test
    fun `bootstrapping allocates under the data-module root and registers the index`() =
        runBlocking {
            val indexUri = collection.ensureIndex(webId, storage, isPrivate = true, container = null)

            assertEquals("${root}index", indexUri)
            assertTrue(fake.store.containsKey(indexUri))
            assertEquals(listOf(indexUri), privateIndex().getInstances(widget))
        }

    @Test
    fun `an already registered index is reused rather than reallocated`() = runBlocking<Unit> {
        val first = collection.ensureIndex(webId, storage, isPrivate = true, container = null)
        val second = collection.ensureIndex(webId, storage, isPrivate = true, container = null)

        assertEquals(first, second)
        assertEquals(listOf(first), privateIndex().getInstances(widget))
    }

    @Test
    fun `each entity is allocated its own container beside the index`() = runBlocking<Unit> {
        val indexUri = collection.ensureIndex(webId, storage, isPrivate = true, container = null)

        val first = collection.allocateEntity(webId, indexUri)
        val second = collection.allocateEntity(webId, indexUri)

        assertNotEquals(first.container, second.container)
        assertTrue(first.container.startsWith(root), first.container)
        assertEquals("${first.container}widget", first.documentUri)
        assertEquals("${first.documentUri}#this", first.subjectUri)
        assertEquals(first.container, collection.entityContainerOf(first.documentUri))
    }

    @Test
    fun `the index of an entity is resolved by matching its collection container`() = runBlocking<Unit> {
        val indexUri = collection.ensureIndex(webId, storage, isPrivate = true, container = null)
        val entity = collection.allocateEntity(webId, indexUri)

        assertEquals(indexUri, collection.indexFor(webId, entity.subjectUri))
    }

    @Test
    fun `an entity outside the registered collections is in no index`() = runBlocking<Unit> {
        collection.ensureIndex(webId, storage, isPrivate = true, container = null)

        assertNull(collection.indexFor(webId, "https://bob.pod/datamodule/widgets/w1/widget#this"))
        assertNull(collection.indexFor(webId, "https://alice.pod/pictures/w1/widget#this"))
    }

    @Test
    fun `an entity in a shared container is found by following its membership`() = runBlocking<Unit> {
        val shared = "https://bob.pod/datamodule/widgets/w1/"
        val documentUri = "${shared}widget"
        fake.put(
            SolidContainer(
                shared,
                "text/turtle",
                listOf(RdfQuad(shared, LDP.CONTAINS, documentUri)),
                null,
            ),
        )

        val found = collection.findEntity(webId, shared)

        assertEquals(documentUri, found.documentUri)
        assertEquals("$documentUri#this", found.subjectUri)
    }

    @Test
    fun `an unconventionally named entity is still found by its type`() = runBlocking<Unit> {
        val shared = "https://bob.pod/datamodule/widgets/w2/"
        val documentUri = "${shared}renamed.ttl"
        fake.put(
            SolidContainer(
                shared,
                "text/turtle",
                listOf(RdfQuad(shared, LDP.CONTAINS, documentUri)),
                null,
            ),
        )
        fake.put(
            SolidRDFResource(
                documentUri,
                "text/turtle",
                listOf(RdfQuad("$documentUri#it", RDF.TYPE, widget)),
                null,
            ),
        )

        val found = collection.findEntity(webId, shared)

        assertEquals("$documentUri#it", found.subjectUri)
    }
}
