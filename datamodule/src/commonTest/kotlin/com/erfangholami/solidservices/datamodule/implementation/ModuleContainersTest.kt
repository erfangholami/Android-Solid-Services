package com.erfangholami.solidservices.datamodule.implementation

import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.solidCatching
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.typeindex.PublicTypeIndex
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.datamodule.DATA_MODULE_ROOT
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.testing.InMemoryPodResourceManager
import com.erfangholami.solidservices.testing.inMemoryPod
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A host decides whether a resource belongs to a module from these containers, so they have to
 * name every registered collection plus the root a fresh one would land in, and nothing else.
 */
class ModuleContainersTest {

    private val webId = "https://alice.pod/profile/card#me"
    private val storage = "https://alice.pod/"
    private val privateIndexUri = "https://alice.pod/settings/privateTypeIndex"
    private val publicIndexUri = "https://alice.pod/settings/publicTypeIndex"
    private val widget = "https://example.org/Widget"
    private val widgets = "${DATA_MODULE_ROOT}widgets/"

    private fun podWithStorage(
        seedPrivate: PrivateTypeIndex.() -> Unit = {},
        seedPublic: PublicTypeIndex.() -> Unit = {},
    ): InMemoryPodResourceManager =
        inMemoryPod(webId, privateIndexUri, publicIndexUri, seedPrivateIndex = seedPrivate, seedPublicIndex = seedPublic)
            .apply {
                val profile = store[webId] as WebId
                put(WebId(webId, profile.getAllQuads() + RdfQuad(webId, PIM.STORAGE, storage)))
            }

    @Test
    fun `the containers are those of each registered collection and the one for a new collection`() = runBlocking<Unit> {
        val pod = podWithStorage(
            seedPrivate = { addInstance(widget, "https://alice.pod/datamodule/widgets/w1/index#this") },
            seedPublic = { addInstance(widget, "https://alice.pod/shared/friends/index#this") },
        )

        val roots = moduleContainers(pod, webId, widget, widgets)

        assertEquals(
            listOf("https://alice.pod/datamodule/widgets/w1/", "https://alice.pod/shared/friends/", "$storage$widgets"),
            roots,
        )
    }

    @Test
    fun `a module can lie in each storage of the user`() = runBlocking<Unit> {
        val pod = podWithStorage()
        val profile = pod.store[webId] as WebId
        pod.put(WebId(webId, profile.getAllQuads() + RdfQuad(webId, PIM.STORAGE, "https://alice.pod/second")))

        val roots = moduleContainers(pod, webId, widget, widgets)

        assertEquals(listOf("$storage$widgets", "https://alice.pod/second/$widgets"), roots)
    }

    @Test
    fun `an index that is closed counts as empty`() = runBlocking<Unit> {
        val pod = podWithStorage(seedPrivate = { addInstance(widget, "https://alice.pod/friends/index.ttl#this") })
        val answers = failingFor(pod, publicIndexUri, SolidError.fromHttp(403))

        val roots = moduleContainers(answers, webId, widget, widgets)

        assertEquals(listOf("https://alice.pod/friends/", "$storage$widgets"), roots)
    }

    @Test
    fun `a pod that does not answer gives a failure and not an empty list`() = runBlocking<Unit> {
        val answers = failingFor(podWithStorage(), privateIndexUri, SolidError.Network())

        val result = solidCatching { moduleContainers(answers, webId, widget, widgets) }

        assertEquals(SolidErrorCode.NETWORK, result.errorOrNull()?.code)
    }

    private fun failingFor(pod: SolidResourceManager, uri: String, error: SolidError): SolidResourceManager =
        object : SolidResourceManager by pod {
            override suspend fun <T : Resource> read(webId: String, resource: String, clazz: ResourceClass<T>): SolidResult<T> =
                if (resource == uri) SolidResult.Failure(error) else pod.read(webId, resource, clazz)
        }
}
