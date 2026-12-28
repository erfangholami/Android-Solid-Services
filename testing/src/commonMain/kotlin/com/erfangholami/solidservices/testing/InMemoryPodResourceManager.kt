package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.typeindex.PublicTypeIndex
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlin.uuid.Uuid

class InMemoryPodResourceManager : SolidResourceManager {

    val store: MutableMap<String, Resource> = mutableMapOf()
    val deletedUris: MutableList<String> = mutableListOf()
    val rawPuts: MutableMap<String, ByteArray> = mutableMapOf()
    val patches: MutableList<Pair<String, String>> = mutableListOf()
    val headCalls: MutableList<String> = mutableListOf()
    val failDeletesFor: MutableSet<String> = mutableSetOf()
    val failures: MutableMap<String, SolidError> = mutableMapOf()
    var conflictOnExistingCreate: Boolean = false

    fun put(resource: Resource) {
        store[resource.getIdentifier()] = resource
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> read(
        webId: String,
        resource: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> =
        failures[resource]?.let { SolidResult.Failure(it) }
            ?: store[resource]?.let { SolidResult.Success(it as T) }
            ?: SolidResult.Failure(SolidError.fromHttp(404, "not found: $resource"))

    override suspend fun <T : Resource> create(
        webId: String,
        resource: T,
    ): SolidResult<T> {
        if (conflictOnExistingCreate && store.containsKey(resource.getIdentifier())) {
            return SolidResult.Failure(
                SolidError.fromHttp(409, "already exists: ${resource.getIdentifier()}"),
            )
        }
        put(resource)
        return SolidResult.Success(resource)
    }

    override suspend fun <T : Resource> update(
        webId: String,
        newResource: T,
        ifMatch: String?,
        ifUnmodifiedSince: String?,
    ): SolidResult<T> {
        put(newResource)
        return SolidResult.Success(newResource)
    }

    override suspend fun delete(
        webId: String,
        resourceUri: String,
        ifMatch: String?,
    ): SolidResult<Boolean> {
        if (resourceUri in failDeletesFor) {
            return SolidResult.Failure(SolidError.fromHttp(409, "delete failed (test): $resourceUri"))
        }
        deletedUris.add(resourceUri)
        if (resourceUri.endsWith("/")) {
            store.keys.filter { it.startsWith(resourceUri) }.forEach { store.remove(it) }
            rawPuts.keys.filter { it.startsWith(resourceUri) }.toList().forEach { rawPuts.remove(it) }
        } else {
            store.remove(resourceUri)
            rawPuts.remove(resourceUri)
        }
        return SolidResult.Success(true)
    }

    override suspend fun <T : Resource> delete(
        webId: String,
        resource: T,
    ): SolidResult<T> {
        delete(webId, resource.getIdentifier())
        return SolidResult.Success(resource)
    }

    override suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
    ): SolidResult<Unit> {
        rawPuts[uri] = body
        return SolidResult.Success(Unit)
    }

    override suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> {
        headCalls += uri
        failures[uri]?.let { return SolidResult.Failure(it) }
        return if (store.containsKey(uri) || rawPuts.containsKey(uri)) {
            SolidResult.Success(SolidMetadata.EMPTY.copy(aclUri = "$uri.acl"))
        } else {
            SolidResult.Failure(SolidError.fromHttp(404, "not found: $uri"))
        }
    }

    override suspend fun headPublic(uri: String): SolidResult<SolidMetadata> =
        SolidResult.Success(SolidMetadata.EMPTY)

    override suspend fun <T : Resource> readPublic(
        uri: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = read("", uri, clazz)

    override suspend fun patch(
        webId: String,
        uri: String,
        patch: N3Patch,
        ifMatch: String?,
    ): SolidResult<Unit> = patchRaw(webId, uri, patch.toString(), ifMatch)

    override suspend fun patchRaw(
        webId: String,
        uri: String,
        n3Body: String,
        ifMatch: String?,
    ): SolidResult<Unit> {
        patches.add(uri to n3Body)
        return SolidResult.Success(Unit)
    }

    override suspend fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Map<String, String>,
    ): SolidResult<String?> {
        val slug = additionalHeaders["Slug"] ?: Uuid.random().toString()
        val location = uri.trimEnd('/') + "/" + slug
        rawPuts[location] = body
        return SolidResult.Success(location)
    }

    override suspend fun <T : Resource> createInContainer(
        webId: String,
        containerUri: String,
        resource: T,
    ): SolidResult<String?> {
        val location = resource.getIdentifier().takeIf { it.startsWith(containerUri) }
            ?: (containerUri.trimEnd('/') + "/" + Uuid.random())
        put(resource)
        return SolidResult.Success(location)
    }
}

/**
 * Seeds a pod with the identity and both type indexes every data-module test needs before it can
 * assert anything, so a test starts at its first real assertion.
 */
fun inMemoryPod(
    webId: String,
    privateTypeIndexUri: String,
    publicTypeIndexUri: String,
    conflictOnExistingCreate: Boolean = false,
    storage: String? = null,
    seedPrivateIndex: PrivateTypeIndex.() -> Unit = {},
    seedPublicIndex: PublicTypeIndex.() -> Unit = {},
): InMemoryPodResourceManager = InMemoryPodResourceManager().apply {
    this.conflictOnExistingCreate = conflictOnExistingCreate
    put(
        WebId(
            webId,
            listOfNotNull(
                RdfQuad(webId, Solid.PRIVATE_TYPE_INDEX, privateTypeIndexUri),
                RdfQuad(webId, Solid.PUBLIC_TYPE_INDEX, publicTypeIndexUri),
                storage?.let { RdfQuad(webId, PIM.STORAGE, it) },
            ),
        ),
    )
    put(
        PrivateTypeIndex(privateTypeIndexUri, "application/ld+json", null, null)
            .apply(seedPrivateIndex),
    )
    put(
        PublicTypeIndex(publicTypeIndexUri, "application/ld+json", null, null)
            .apply(seedPublicIndex),
    )
}
