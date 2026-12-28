package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.PlatformLog
import com.erfangholami.solidservices.core.util.getETag
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read

private const val TAG = "AcpBackend"

@InternalSolidApi
public class AcpBackend(private val rm: SolidResourceManager) : AccessBackend {

    override suspend fun grant(
        webId: String,
        resourceUri: String,
        mode: ShareMode,
        receiver: ShareReceiver,
        isContainer: Boolean,
        includeImpliedModes: Boolean,
    ) {
        if (receiver is ShareReceiver.GroupReceiver) {
            throw SolidError.UnsupportedAuthBackend(resourceUri, backend = "ACP (group receivers)").asException()
        }
        change(webId, resourceUri) {
            remove(receiver, alsoDenials = true)
            ensureOwner(webId, isContainer)
            add(receiver, if (includeImpliedModes) mode.impliedAclModes() else setOf(mode.toAclPredicate()), isContainer)
        }
    }

    override suspend fun revoke(
        webId: String,
        resourceUri: String,
        receiver: ShareReceiver,
        isContainer: Boolean,
    ): Unit = change(webId, resourceUri) {
        remove(receiver, alsoDenials = false)
        ensureOwner(webId, isContainer)
    }

    override suspend fun listAccess(
        webId: String,
        resourceUri: String,
    ): List<ReceiverAccess> = readAcr(webId, resourceUri).policies.receivers(webId)

    override suspend fun ensureOwnerOnly(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    ) {
        if (isAlreadyOwnerOnly(rm.head(webId, targetUri).getOrNull()?.wacAllow)) return
        reclaimOwnerControl(webId, targetUri, isContainer)
    }

    override suspend fun reclaimOwnerControl(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    ): Unit = change(webId, targetUri) { ensureOwner(webId, isContainer) }

    private suspend fun change(webId: String, resourceUri: String, edit: AccessPolicies.() -> Unit): Unit = changeRules {
        val acr = readAcr(webId, resourceUri)
        val before = acr.policies.rules
        acr.policies.edit()
        if (acr.policies.rules != before) {
            acr.policies.describe(resourceUri)
            rm.writeRules(webId, acr.uri, acr.policies.rules, ifMatch = acr.etag)
        }
    }

    private class Acr(val uri: String, val policies: AccessPolicies, val etag: String?)

    private suspend fun readAcr(webId: String, resourceUri: String): Acr {
        val acrUri = rm.head(webId, resourceUri).getOrThrow().aclUri
            ?: throw SolidError.UnsupportedAuthBackend(resourceUri, backend = "ACP").asException()
        return when (val read = rm.read<SolidRDFResource>(webId, acrUri)) {
            is SolidResult.Success -> Acr(acrUri, AccessPolicies(acrUri, read.value.getAllQuads()), read.value.getHeaders().getETag())
            is SolidResult.Failure -> when (read.error.code) {
                SolidErrorCode.NOT_FOUND -> Acr(acrUri, AccessPolicies(acrUri, emptyList()), etag = null)
                SolidErrorCode.MALFORMED, SolidErrorCode.UNEXPECTED_RESPONSE -> {
                    PlatformLog.warning(TAG, "The ACR at $acrUri is not readable; it stays as it is.", read.error.cause)
                    throw SolidError.UnsupportedAuthBackend(resourceUri, backend = "ACP (unreadable ACR)").asException()
                }

                else -> throw read.error.asException()
            }
        }
    }
}
