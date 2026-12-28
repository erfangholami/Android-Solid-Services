package com.erfangholami.solidservices.sharing

import com.erfangholami.solidservices.core.access.SolidACLResource
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.ResourceClass
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.resource.type
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.vocab.PIM
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.sharing.model.rdf.GivenSharesIndexRDF
import com.erfangholami.solidservices.testing.readNTriples

internal class InMemorySharingPod(
    private val ownerWebId: String,
    private val podRoot: String,
    private val rulesSuffix: String = ".acl",
) : SolidResourceManager {

    private class Doc(val body: ByteArray, val etag: String)

    private val acls = mutableMapOf<String, Doc>()
    private var etagSeq = 0

    val aclPutLog: MutableList<String> = mutableListOf()

    private val givenIndexUri = "${podRoot}solidshare/shares/given_shares.ttl"

    private fun isAcl(s: String) = s.endsWith(rulesSuffix)

    override suspend fun head(webId: String, uri: String): SolidResult<SolidMetadata> {
        val s = uri.toString()
        return if (isAcl(s)) {
            acls[s]?.let { SolidResult.Success(SolidMetadata.EMPTY.copy(etag = it.etag)) }
                ?: SolidResult.Failure(SolidError.fromHttp(404, "no ACL at $s"))
        } else {
            SolidResult.Success(SolidMetadata.EMPTY.copy(aclUri = "$s$rulesSuffix"))
        }
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : Resource> read(
        webId: String,
        resource: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> {
        val s = resource
        return when {
            clazz.type == WebId::class && s == ownerWebId ->
                SolidResult.Success(
                    WebId(
                        ownerWebId,
                        listOf(RdfQuad(ownerWebId, PIM.STORAGE, podRoot)),
                    ) as T,
                )

            clazz.type == SolidACLResource::class -> {
                val doc = acls[s] ?: return SolidResult.Failure(SolidError.fromHttp(404, "no ACL: $s"))
                val quads = readNTriples(doc.body.decodeToString(), resource)
                SolidResult.Success(
                    SolidACLResource(resource, quads, SolidHeaders(mapOf("ETag" to listOf(doc.etag)))) as T,
                )
            }

            clazz.type == SolidRDFResource::class && isAcl(s) -> {
                val doc = acls[s] ?: return SolidResult.Failure(SolidError.fromHttp(404, "no ACR: $s"))
                SolidResult.Success(SolidRDFResource(s, "application/n-triples", readNTriples(doc.body.decodeToString(), s), SolidHeaders(mapOf("ETag" to listOf(doc.etag)))) as T)
            }

            clazz.type == GivenSharesIndexRDF::class ->
                SolidResult.Success(
                    GivenSharesIndexRDF(resource, "application/ld+json", emptyList(), null) as T,
                )

            else -> SolidResult.Failure(SolidError.fromHttp(404, "not served: $s as ${clazz.type.simpleName}"))
        }
    }

    override suspend fun putRaw(
        webId: String,
        uri: String,
        contentType: String,
        body: ByteArray,
        ifMatch: String?,
        linkHeader: String?,
    ): SolidResult<Unit> {
        aclPutLog += uri.toString()
        etagSeq++
        acls[uri.toString()] = Doc(body, "etag-$etagSeq")
        return SolidResult.Success(Unit)
    }

    override suspend fun patch(
        webId: String,
        uri: String,
        patch: N3Patch,
        ifMatch: String?,
    ): SolidResult<Unit> =
        if (uri.toString() == givenIndexUri) {
            SolidResult.Failure(SolidError.fromHttp(500, "index patch boom (test)"))
        } else {
            SolidResult.Success(Unit)
        }

    override suspend fun <T : Resource> create(webId: String, resource: T): SolidResult<T> =
        SolidResult.Success(resource)

    override suspend fun <T : Resource> update(
        webId: String,
        newResource: T,
        ifMatch: String?,
        ifUnmodifiedSince: String?,
    ): SolidResult<T> = SolidResult.Success(newResource)

    override suspend fun <T : Resource> readPublic(
        uri: String,
        clazz: ResourceClass<T>,
    ): SolidResult<T> = read("", uri, clazz)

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
