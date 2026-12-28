package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.concurrent.SingleInstance
import com.erfangholami.solidservices.core.io.InputStream
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidContainer
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidSourceReference
import com.erfangholami.solidservices.core.resource.resourceClass
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.PlatformLog
import com.erfangholami.solidservices.core.vocab.LDP
import com.erfangholami.solidservices.http.SolidSession
import com.erfangholami.solidservices.http.StreamingResource
import com.erfangholami.solidservices.http.implementation.SolidHttpClient
import com.erfangholami.solidservices.http.implementation.addressOf
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal class SolidResourceManagerImplementation(
    session: SolidSession,
    private val http: SolidHttpClient = SolidHttpClient(session),
) : SolidResourceManager {

    companion object {
        private const val RESOURCE_LOG_TAG = "SolidResourceManager"

        private const val MAX_CONCURRENT_DELETES = 6
        private const val MAX_DELETE_ATTEMPTS = 4
        private const val DELETE_RETRY_BASE_DELAY_MS = 500L
        private val TRANSIENT_DELETE_STATUS_CODES = setOf(408, 429, 500, 502, 503, 504)
        private val CONTAINER_TYPES =
            setOf(LDP.BASIC_CONTAINER, LDP.CONTAINER, LDP.DIRECT_CONTAINER, LDP.INDIRECT_CONTAINER)

        private val shared = SingleInstance<SolidResourceManager>()

        internal fun getInstance(session: SolidSession): SolidResourceManager =
            shared.getOrCreate(session) { SolidResourceManagerImplementation(session) }

        internal fun setHttpTrace(enabled: Boolean) {
            SolidHttpClient.debugTrace = enabled
        }
    }

    override suspend fun head(
        webId: String,
        uri: String,
    ): SolidResult<SolidMetadata> = withContext(Dispatchers.IO) {
        http.head(webId, uri)
    }

    override suspend fun <T : Resource> read(
        webId: String,
        resource: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = withContext(Dispatchers.IO) {
        http.get(webId, resource, clazz).onSuccess { value ->
            if (value is SolidContainer) addMetadata(webId, resource, value)
        }
    }

    override suspend fun listContainer(
        webId: String,
        containerUri: String,
        enrichWithHead: Boolean,
    ): SolidResult<List<SolidSourceReference>> = withContext(Dispatchers.IO) {
        http.get(webId, containerUri, resourceClass<SolidContainer>())
            .onSuccess { if (enrichWithHead) addMetadata(webId, containerUri, it) }
            .map { it.getContained() }
    }

    override suspend fun <T : Resource> create(
        webId: String,
        resource: T,
    ): SolidResult<T> = withContext(Dispatchers.IO) {
        val result = http.put(webId, resource, ifNoneMatchStar = true)
        if (result.errorOrNull()?.code == SolidErrorCode.PRECONDITION_FAILED) {
            SolidResult.Failure(SolidError.fromHttp(409, "Resource already exists"))
        } else {
            result
        }
    }

    override suspend fun <T : Resource> update(
        webId: String,
        newResource: T,
        ifMatch: String?,
        ifUnmodifiedSince: String?,
    ): SolidResult<T> = withContext(Dispatchers.IO) {
        http.put(webId, newResource, ifMatch = ifMatch, ifUnmodifiedSince = ifUnmodifiedSince)
    }

    override suspend fun patch(
        webId: String,
        uri: String,
        patch: N3Patch,
        ifMatch: String?,
    ): SolidResult<Unit> = withContext(Dispatchers.IO) {
        http.patch(webId, uri, patch, ifMatch)
    }

    override suspend fun patchRaw(
        webId: String,
        uri: String,
        n3Body: String,
        ifMatch: String?,
    ): SolidResult<Unit> = withContext(Dispatchers.IO) {
        http.patchRaw(webId, uri, n3Body, ifMatch)
    }

    override suspend fun <T : Resource> delete(
        webId: String,
        resource: T,
    ): SolidResult<T> =
        delete(webId, resource.getIdentifier(), isContainer = resource is SolidContainer).map { resource }

    override suspend fun delete(
        webId: String,
        resourceUri: String,
        ifMatch: String?,
    ): SolidResult<Boolean> = delete(webId, resourceUri, isContainer = false, ifMatch)

    private suspend fun delete(
        webId: String,
        uri: String,
        isContainer: Boolean,
        ifMatch: String? = null,
    ): SolidResult<Boolean> = withContext(Dispatchers.IO) {
        addressOf(uri).flatMap { address ->
            if (isContainer || address.endsWith("/")) {
                deleteTree(webId, address, Semaphore(MAX_CONCURRENT_DELETES))
            } else {
                http.delete(webId, address, ifMatch)
            }
        }
    }

    override suspend fun post(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        additionalHeaders: Map<String, String>,
    ): SolidResult<String?> = withContext(Dispatchers.IO) {
        http.post(webId, uri, contentType, body, additionalHeaders)
    }

    override suspend fun <T : Resource> createInContainer(
        webId: String,
        containerUri: String,
        resource: T,
    ): SolidResult<String?> = withContext(Dispatchers.IO) {
        http.postResource(webId, containerUri, resource)
    }

    override suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
    ): SolidResult<Unit> = withContext(Dispatchers.IO) {
        http.putRaw(webId, uri, contentType, body, ifMatch, linkHeader)
    }

    override suspend fun readStream(webId: String, uri: String): SolidResult<StreamingResource> =
        http.getStream(webId, uri)

    override suspend fun writeStream(
        webId: String,
        uri: String,
        contentType: String,
        contentLength: Long?,
        ifMatch: String?,
        onProgress: ((bytesWritten: Long, total: Long?) -> Unit)?,
        openSource: () -> InputStream,
    ): SolidResult<Unit> =
        http.putStream(webId, uri, contentType, contentLength, ifMatch, onProgress, openSource)

    override suspend fun <T : Resource> readPublic(
        uri: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = withContext(Dispatchers.IO) {
        http.getPublic(uri, clazz)
    }

    override suspend fun headPublic(uri: String): SolidResult<SolidMetadata> =
        withContext(Dispatchers.IO) { http.headPublic(uri) }

    private suspend fun addMetadata(webId: String, containerUri: String, container: SolidContainer) = coroutineScope {
        val members = container.getContained().map { member ->
            async {
                if (pathInside(containerUri, member.identifier) == null) member else withMetadata(webId, member)
            }
        }
        container.enrichContained(members.awaitAll())
    }

    private suspend fun withMetadata(webId: String, member: SolidSourceReference): SolidSourceReference =
        when (val head = http.head(webId, member.identifier)) {
            is SolidResult.Success -> member.copy(headMetadata = head.value)
            is SolidResult.Failure -> {
                PlatformLog.warning(
                    RESOURCE_LOG_TAG,
                    "read: HEAD failed for ${member.identifier} (${head.error.code}: ${head.error.message}); " +
                        "returning ref without metadata.",
                    head.error.cause,
                )
                member
            }
        }

    private suspend fun deleteTree(
        webId: String,
        containerUri: String,
        gate: Semaphore,
    ): SolidResult<Boolean> {
        val container = http.get(webId, containerUri, resourceClass<SolidContainer>()).getOrElse { error ->
            return if (error.code == SolidErrorCode.NOT_FOUND) SolidResult.Success(true) else SolidResult.Failure(error)
        }
        val failures = coroutineScope {
            container.getContained()
                .map { member -> async { deleteMember(webId, containerUri, member, gate) } }
                .awaitAll()
                .count { it.isFailure }
        }
        if (failures > 0) {
            return SolidResult.Failure(
                SolidError.fromHttp(
                    409,
                    "Could not delete $failures contained resource(s) under $containerUri; container left intact",
                ),
            )
        }
        return deleteWithRetry(webId, containerUri, gate)
    }

    private suspend fun deleteMember(
        webId: String,
        containerUri: String,
        member: SolidSourceReference,
        gate: Semaphore,
    ): SolidResult<Boolean> {
        if (pathInside(containerUri, member.identifier) == null) {
            PlatformLog.warning(
                RESOURCE_LOG_TAG,
                "delete: the list of $containerUri names ${member.identifier}, which is not inside it; not deleted.",
            )
            return SolidResult.Failure(SolidError.Malformed("A member is not inside its container."))
        }
        val isContainer = member.isContainerByUri() || member.types.any { it in CONTAINER_TYPES }
        return if (isContainer) {
            deleteTree(webId, member.identifier, gate)
        } else {
            deleteWithRetry(webId, member.identifier, gate)
        }
    }

    private suspend fun deleteWithRetry(
        webId: String,
        uri: String,
        gate: Semaphore,
    ): SolidResult<Boolean> {
        var attempt = 0
        while (true) {
            val result = gate.withPermit { http.delete(webId, uri) }
            when {
                result is SolidResult.Success -> return result

                result is SolidResult.Failure && result.error.code == SolidErrorCode.NOT_FOUND ->
                    return SolidResult.Success(true)

                attempt < MAX_DELETE_ATTEMPTS - 1 && result.isTransientFailure() -> {
                    delay(DELETE_RETRY_BASE_DELAY_MS shl attempt)
                    attempt++
                }

                else -> return result
            }
        }
    }

    private fun SolidResult<Boolean>.isTransientFailure(): Boolean = when (this) {
        is SolidResult.Success -> false
        is SolidResult.Failure -> {
            val status = error.httpStatus
            status == null || status in TRANSIENT_DELETE_STATUS_CODES
        }
    }
}
