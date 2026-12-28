package com.erfangholami.androidsolidservices.api.access

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.shared.model.access.WacAllow
import com.erfangholami.androidsolidservices.shared.model.resource.SolidMetadata
import com.erfangholami.androidsolidservices.shared.util.IriUtils

private const val ACR_SUFFIX = ".acr"

internal fun pickBackend(
    metadata: SolidMetadata,
    resourceUri: String,
    wac: WacBackend,
    acp: AcpBackend,
): AccessBackend = if (looksLikeWacSidecar(metadata.aclUri, resourceUri)) wac else acp

private fun looksLikeWacSidecar(aclUri: String?, resourceUri: String): Boolean {
    if (aclUri == null || !IriUtils.isValid(aclUri) || !IriUtils.isValid(resourceUri)) return false
    val acl = Iri.parse(aclUri)
    val resource = Iri.parse(resourceUri)
    return !acl.path.endsWith(ACR_SUFFIX) &&
            acl.scheme.equals(resource.scheme, ignoreCase = true) &&
            acl.host.equals(resource.host, ignoreCase = true) &&
            acl.port == resource.port
}

internal fun isAlreadyOwnerOnly(wacAllow: WacAllow?): Boolean {
    val wa = wacAllow ?: return false
    return wa.canRead() && wa.canWrite() && wa.canControl() && wa.publicModes.isEmpty()
}
