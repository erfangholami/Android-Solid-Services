package com.erfangholami.androidsolidservices.api.sharing.implementation

import com.erfangholami.androidsolidservices.api.notifications.NotificationsManager
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.api.resource.readPublic
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.model.sharing.GivenShare
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver
import com.erfangholami.androidsolidservices.shared.rdf.patch.N3Patch
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.util.IriUtils
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.util.encodeIri
import com.erfangholami.androidsolidservices.shared.util.getETag
import com.erfangholami.androidsolidservices.shared.util.nowIsoDateTime
import com.erfangholami.androidsolidservices.shared.vocab.DC
import com.erfangholami.androidsolidservices.shared.vocab.FOAF

internal class GivenSharesEngine(
    private val rm: SolidResourceManager,
    private val helper: SharingManagerHelper,
    private val notifications: NotificationsManager,
    private val scanner: PodShareScanner,
) {

    suspend fun getStoredGivenShares(
        webId: String,
    ): SolidResult<List<GivenShare>> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)
        helper.readGivenShares(webId, podRoot)
    }

    suspend fun refreshGivenShares(
        webId: String,
    ): SolidResult<List<GivenShare>> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)
        val stored = helper.readGivenShares(webId, podRoot)

        val verified = mutableListOf<GivenShare>()
        val observedResourceUris = mutableSetOf<String>()
        val goneResourceUris = mutableSetOf<String>()
        stored.map { it.resourceUri }.distinct().forEach { resourceUri ->
            val canonicalUri = encodeIri(resourceUri)
            val live = runCatching { helper.getSharesFromAcl(webId, canonicalUri) }
            if (live.isSuccess) {
                observedResourceUris += resourceUri
                verified += live.getOrDefault(emptyList())
                return@forEach
            }
            if (helper.resourceIsGone(webId, canonicalUri)) {
                goneResourceUris += resourceUri
                PlatformLog.info(
                    TAG,
                    "refreshGivenShares: $resourceUri no longer exists on the pod; " +
                            "pruning its stale index rows.",
                )
            } else {
                PlatformLog.warning(
                    TAG,
                    "refreshGivenShares: ACL read failed for $resourceUri; " +
                            "skipping prune for this resource to avoid losing index rows.",
                    live.exceptionOrNull(),
                )
            }
        }

        val verifiedByPair: Map<Pair<String, String>, Set<ShareMode>> =
            verified.groupBy { it.receiver.toRdfSubject() to it.resourceUri }
                .mapValues { (_, list) -> list.map { it.mode }.toSet() }

        val storedPairs = stored.map { it.receiver.toRdfSubject() to it.resourceUri }.toSet()
        val storedPairToReceiver = stored.associate {
            (it.receiver.toRdfSubject() to it.resourceUri) to it.receiver
        }
        val storedByPair = stored.groupBy { it.receiver.toRdfSubject() to it.resourceUri }
        val storedPairToCreated = storedByPair
            .mapValues { (_, list) -> list.firstNotNullOfOrNull { it.createdAt } }

        verifiedByPair.forEach { (pair, modes) ->
            val receiver = storedPairToReceiver[pair]
                ?: verified.first {
                    it.receiver.toRdfSubject() == pair.first && it.resourceUri == pair.second
                }.receiver
            helper.setShareModesForReceiver(
                webId, podRoot,
                resourceUri = pair.second,
                receiver = receiver,
                modes = modes,
                createdAt = storedPairToCreated[pair],
                resourceType = storedByPair[pair]?.firstNotNullOfOrNull { it.resourceType },
                resourceName = storedByPair[pair]?.firstNotNullOfOrNull { it.resourceName },
            )
        }

        (storedPairs - verifiedByPair.keys).forEach { pair ->
            if (pair.second !in observedResourceUris && pair.second !in goneResourceUris) {
                return@forEach
            }
            val receiver = storedPairToReceiver[pair] ?: return@forEach
            helper.removeGivenShare(webId, podRoot, pair.second, receiver)
        }

        helper.readGivenShares(webId, podRoot)
    }

    suspend fun getGivenSharesForResource(
        webId: String,
        resourceUri: String,
    ): SolidResult<List<GivenShare>> = wrapSharing {
        val canonicalUri = encodeIri(resourceUri)
        val live = runCatching { helper.getSharesFromAcl(webId, canonicalUri) }
        if (live.isSuccess) return@wrapSharing live.getOrDefault(emptyList())
        if (!helper.resourceIsGone(webId, canonicalUri)) throw live.exceptionOrNull()!!
        PlatformLog.info(
            TAG,
            "getGivenSharesForResource: $resourceUri no longer exists; returning the stored " +
                    "index rows so the caller can still clear them.",
        )
        val podRoot = helper.getPodRoot(webId)
        helper.readGivenShares(webId, podRoot).filter { it.resourceUri == canonicalUri }
    }

    suspend fun purgeGivenShares(
        webId: String,
        resourceUri: String,
        includeDescendants: Boolean,
        notifyReceivers: Boolean,
    ): SolidResult<List<GivenShare>> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)
        val canonicalUri = encodeIri(resourceUri)
        val exactUris = setOf(canonicalUri, resourceUri)
        val prefixes = exactUris.map { it.ensureTrailingSlash() }.toSet()
        val affected = helper.readGivenShares(webId, podRoot).filter { row ->
            row.resourceUri in exactUris ||
                    (includeDescendants && prefixes.any { row.resourceUri.startsWith(it) })
        }
        affected.distinctBy { it.receiver.toRdfSubject() to it.resourceUri }.forEach { row ->
            runCatching {
                helper.removeGivenShare(webId, podRoot, row.resourceUri, row.receiver)
            }.onFailure { t ->
                PlatformLog.warning(TAG, "purgeGivenShares: could not remove the row for ${row.resourceUri}.", t)
            }
            val receiver = row.receiver
            if (notifyReceivers && receiver is ShareReceiver.WebIdReceiver) {
                runCatching {
                    notifications.sendUndo(webId, receiver.webId, row.resourceUri)
                }.onFailure { t ->
                    PlatformLog.warning(
                        TAG,
                        "purgeGivenShares: could not tell ${receiver.webId} that " +
                                "${row.resourceUri} is gone; their list self-heals on refresh.",
                        t,
                    )
                }
            }
        }
        affected
    }

    suspend fun rebuildGivenIndex(
        webId: String,
    ): SolidResult<List<GivenShare>> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)

        val scan = scanner.scanPod(webId, podRoot)
        if (!scan.complete) {
            PlatformLog.warning(
                TAG,
                "rebuildGivenIndex: pod scan under $podRoot was partial — some " +
                        "resources could not be read (e.g. a deleted/locked ACL returning " +
                        "403). Rebuilt the index from the readable resources; stored rows " +
                        "for the unreadable ones were preserved.",
            )
        }

        val previous = helper.readGivenShares(webId, podRoot)
        val previousByPair = previous.groupBy { it.receiver.toRdfSubject() to it.resourceUri }
        val previousPairToCreated = previousByPair
            .mapValues { (_, list) -> list.firstNotNullOfOrNull { it.createdAt } }
        previous.map { it.receiver.toRdfSubject() to it.resourceUri }.distinct().forEach { pair ->
            val resourceUri = pair.second
            val observed =
                resourceUri in scan.observedResources || scanner.isExcludedFromScan(resourceUri)
            val gone = !observed &&
                helper.resourceIsGone(webId, encodeIri(resourceUri))
            if (gone) {
                PlatformLog.info(
                    TAG,
                    "rebuildGivenIndex: $resourceUri no longer exists on the pod; dropping its " +
                            "stale index row rather than preserving it as unreadable.",
                )
            }
            if (!observed && !gone) return@forEach
            val receiver = previous.first {
                it.receiver.toRdfSubject() == pair.first && it.resourceUri == resourceUri
            }.receiver
            helper.removeGivenShare(webId, podRoot, resourceUri, receiver)
        }
        scan.shares.groupBy { it.receiver.toRdfSubject() to it.resourceUri }
            .forEach { (pair, list) ->
                helper.setShareModesForReceiver(
                    webId, podRoot,
                    resourceUri = pair.second,
                    receiver = list.first().receiver,
                    modes = list.map { it.mode }.toSet(),
                    createdAt = previousPairToCreated[pair],
                    resourceType = previousByPair[pair]?.firstNotNullOfOrNull { it.resourceType },
                    resourceName = previousByPair[pair]?.firstNotNullOfOrNull { it.resourceName },
                )
            }
        helper.readGivenShares(webId, podRoot)
    }

    suspend fun createShare(
        webId: String,
        resourceUri: String,
        mode: ShareMode,
        receiver: ShareReceiver,
        notifyReceiver: Boolean,
        resourceType: String? = null,
        resourceName: String? = null,
    ): SolidResult<GivenShare> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)
        val canonicalUri = encodeIri(resourceUri)
        val canonicalReceiver = canonicalizeReceiver(webId, receiver)
        val hadGrantBefore = runCatching {
            helper.getSharesFromAcl(webId, canonicalUri).any {
                it.receiver.toRdfSubject() == canonicalReceiver.toRdfSubject()
            }
        }.getOrDefault(false)
        helper.grantAccess(webId, canonicalUri, mode, canonicalReceiver)
        writeOwnerProvenance(webId, canonicalUri)
        val share = GivenShare(
            receiver = canonicalReceiver,
            mode = mode,
            resourceUri = canonicalUri,
            createdAt = nowIsoDateTime(),
            resourceType = resourceType,
            resourceName = resourceName,
        )
        runCatching {
            helper.replaceGivenShare(webId, podRoot, share)
        }.onFailure { t ->
            if (hadGrantBefore) {
                PlatformLog.warning(
                    TAG,
                    "createShare: index write FAILED for $resourceUri, but the receiver held " +
                            "access before this call (mode change) — keeping the live grant " +
                            "rather than revoking it; the index will reconcile on the next " +
                            "successful write or rebuildGivenIndex.",
                    t,
                )
            } else {
                runCatching { helper.revokeAccess(webId, canonicalUri, canonicalReceiver) }.onFailure { rb ->
                    PlatformLog.error(
                        TAG,
                        "createShare: index write FAILED and rollback of the WAC grant for " +
                                "$resourceUri also failed — ACL and index are now divergent; a " +
                                "rebuildGivenIndex is required to reconcile.",
                        rb,
                    )
                }
            }
            throw t
        }
        if (notifyReceiver && canonicalReceiver is ShareReceiver.WebIdReceiver) {
            runCatching {
                notifications.sendOffer(
                    webId, canonicalReceiver.webId, canonicalUri, mode,
                    resourceType = resourceType, resourceName = resourceName,
                )
            }.onFailure { t ->
                PlatformLog.warning(
                    TAG,
                    "createShare: failed to notify ${canonicalReceiver.webId} about $canonicalUri; " +
                            "share is created but receiver was not pinged.",
                    t,
                )
            }
        }
        share
    }

    suspend fun updateShare(
        webId: String,
        resourceUri: String,
        mode: ShareMode,
        receiver: ShareReceiver,
        notifyReceiver: Boolean,
        resourceType: String? = null,
        resourceName: String? = null,
    ): SolidResult<GivenShare> {
        val result = createShare(
            webId, resourceUri, mode, receiver,
            notifyReceiver = false,
            resourceType = resourceType,
            resourceName = resourceName,
        )
        if (notifyReceiver && result is SolidResult.Success) {
            val updated = result.value
            val updatedReceiver = updated.receiver
            if (updatedReceiver is ShareReceiver.WebIdReceiver) {
                runCatching {
                    notifications.sendUpdate(
                        webId, updatedReceiver.webId, updated.resourceUri, mode,
                        resourceType = updated.resourceType, resourceName = updated.resourceName,
                    ).getOrThrow()
                }.onFailure { t ->
                    PlatformLog.warning(
                        TAG,
                        "updateShare: access changed for ${updated.resourceUri} but failed to " +
                                "notify ${updatedReceiver.webId} of the new level; the receiver's " +
                                "view will sync on their next refresh.",
                        t,
                    )
                }
            }
        }
        return result
    }

    suspend fun revokeShare(
        webId: String,
        resourceUri: String,
        receiver: ShareReceiver,
    ): SolidResult<Unit> = wrapSharing {
        val podRoot = helper.getPodRoot(webId)
        helper.ensurePrivateSharesContainer(webId, podRoot)
        val canonicalUri = encodeIri(resourceUri)
        val revoked = runCatching { helper.revokeAccess(webId, canonicalUri, receiver) }
        if (revoked.isFailure) {
            if (!helper.resourceIsGone(webId, canonicalUri)) throw revoked.exceptionOrNull()!!
            PlatformLog.info(
                TAG,
                "revokeShare: $resourceUri no longer exists, so there is no authorization left " +
                        "to narrow; removing its stale index row.",
            )
        }
        runCatching {
            helper.removeGivenShare(webId, podRoot, canonicalUri, receiver)
        }.onFailure { t ->
            PlatformLog.warning(
                TAG,
                "revokeShare: ACL revoke succeeded but index removal for $resourceUri " +
                        "failed; the stale row will be reconciled by the next refreshGivenShares.",
                t,
            )
        }
        if (receiver is ShareReceiver.WebIdReceiver) {
            runCatching {
                notifications.sendUndo(webId, receiver.webId, canonicalUri)
            }.onFailure { t ->
                PlatformLog.warning(
                    TAG,
                    "revokeShare: failed to notify ${receiver.webId} of undo for $resourceUri; " +
                            "ACL is revoked but receiver was not pinged.",
                    t,
                )
            }
        }
    }

    private suspend fun canonicalizeReceiver(
        viewerWebId: String,
        receiver: ShareReceiver,
    ): ShareReceiver {
        if (receiver !is ShareReceiver.WebIdReceiver) return receiver
        if (receiver.webId.contains('#')) return receiver
        val resolved = runCatching { resolveProfileWebId(viewerWebId, receiver.webId) }
            .onFailure { t ->
                PlatformLog.warning(
                    TAG,
                    "canonicalizeReceiver: could not resolve a fragment-qualified WebID for " +
                            "${receiver.webId}; sharing with it as-is (WAC may not match the " +
                            "receiver's real WebID).",
                    t,
                )
            }
            .getOrNull()
        return if (resolved != null) ShareReceiver.WebIdReceiver(resolved) else receiver
    }

    private suspend fun resolveProfileWebId(viewerWebId: String, docIri: String): String? {
        val docStr = encodeIri(docIri)
        val rdf = runCatching {
            rm.readPublic<SolidRDFResource>(docStr).getOrThrow()
        }.getOrElse {
            rm.read<SolidRDFResource>(viewerWebId, docStr).getOrThrow()
        }
        val candidates = rdf.getAllQuads().mapNotNull { q ->
            when {
                q.predicate == FOAF.PRIMARY_TOPIC && !q.isLiteralObject -> q.`object`
                q.predicate == FOAF.IS_PRIMARY_TOPIC_OF && !q.isLiteralObject -> q.subject
                else -> null
            }
        }
        val sameDocFragment = candidates.firstOrNull {
            it != docStr && it.substringBefore('#') == docStr
        }
        return (sameDocFragment ?: candidates.firstOrNull { it != docStr })
            ?.takeIf { IriUtils.isValid(it) }
    }

    private suspend fun writeOwnerProvenance(webId: String, resourceUri: String) {
        runCatching {
            val rdf = rm.read<SolidRDFResource>(webId, resourceUri).getOrThrow()
            val alreadyHasCreator = rdf.getAllQuads().any { it.predicate == DC.CREATOR }
            if (alreadyHasCreator) return
            val etag = rdf.getHeaders().getETag()
            val patch = N3Patch.build { insert(resourceUri, DC.CREATOR, webId) }
            rm.patch(webId, resourceUri, patch, ifMatch = etag).getOrThrow()
        }.onFailure { t ->
            PlatformLog.warning(
                TAG,
                "writeOwnerProvenance: could not stamp dcterms:creator on $resourceUri " +
                        "(likely a non-RDF resource); the share link's owner hint covers this case.",
                t,
            )
        }
    }

    private companion object {
        const val TAG = "SharingManager"
    }
}
