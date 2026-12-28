package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.resources.SolidResourceManager

class FakeSolidResourceManager(
    var onRead: (String) -> SolidResult<Resource> = { notImplemented() },
    var onReadPublic: (String) -> SolidResult<Resource> = { notImplemented() },
    var onHead: (String) -> SolidResult<SolidMetadata> = { SolidResult.Success(SolidMetadata.EMPTY) },
    var onHeadPublic: (String) -> SolidResult<SolidMetadata> = { SolidResult.Success(SolidMetadata.EMPTY) },
    var onPost: (String) -> SolidResult<String?> = { SolidResult.Success(null) },
    var onDelete: (String) -> SolidResult<Boolean> = { SolidResult.Success(true) },
    var onCreate: (Resource) -> SolidResult<Resource> = { SolidResult.Success(it) },
    var onUpdate: (Resource) -> SolidResult<Resource> = { notImplemented() },
    var onPatch: (String, N3Patch) -> SolidResult<Unit> = { _, _ -> SolidResult.Success(Unit) },
    var onPutRaw: (String, ByteArray, String) -> SolidResult<Unit> = { _, _, _ -> SolidResult.Success(Unit) },
) : SolidResourceManager {

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> read(
        webId: String,
        resource: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = onRead(resource) as SolidResult<T>

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> readPublic(
        uri: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = onReadPublic(uri) as SolidResult<T>

    override suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> =
        onHead(uri)

    override suspend fun headPublic(uri: String): SolidResult<SolidMetadata> =
        onHeadPublic(uri)

    override suspend fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Map<String, String>,
    ): SolidResult<String?> = onPost(uri)

    override suspend fun delete(
        webId: String,
        resourceUri: String,
        ifMatch: String?,
    ): SolidResult<Boolean> = onDelete(resourceUri)

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> create(webId: String, resource: T): SolidResult<T> =
        onCreate(resource) as SolidResult<T>

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> update(
        webId: String,
        newResource: T,
        ifMatch: String?,
        ifUnmodifiedSince: String?,
    ): SolidResult<T> = onUpdate(newResource) as SolidResult<T>

    override suspend fun patch(
        webId: String,
        uri: String,
        patch: N3Patch,
        ifMatch: String?,
    ): SolidResult<Unit> = onPatch(uri, patch)

    override suspend fun patchRaw(
        webId: String,
        uri: String,
        n3Body: String,
        ifMatch: String?,
    ): SolidResult<Unit> = notImplemented()

    override suspend fun <T : Resource> delete(webId: String, resource: T): SolidResult<T> =
        notImplemented()

    override suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
    ): SolidResult<Unit> = onPutRaw(uri, body, contentType)

    override suspend fun <T : Resource> createInContainer(
        webId: String,
        containerUri: String,
        resource: T,
    ): SolidResult<String?> = notImplemented()

    companion object {
        private fun <T> notImplemented(): SolidResult<T> =
            SolidResult.Failure(SolidError.fromThrowable(NotImplementedError("not exercised by this test")))
    }
}
