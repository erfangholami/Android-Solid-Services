package com.erfangholami.solidservices.notifications.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.resource.SolidMetadata
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read
import com.erfangholami.solidservices.resources.readPublic

/**
 * An inbox found for the caller's own WebID, and the extended-profile document that advertises
 * it — `null` when the WebID document itself, or a `Link` header on it, carried the link.
 */
@InternalSolidApi
public data class OwnInbox(val uri: String, val advertisedIn: String?)

@InternalSolidApi
public class InboxDiscovery(private val rm: SolidResourceManager) {

    public suspend fun resolveOwnInbox(webId: String): String? = resolveOwnInboxDetailed(webId)?.uri

    public suspend fun resolveOwnInboxDetailed(webId: String): OwnInbox? {
        val profile = runCatching {
            rm.read<WebId>(webId, webId).getOrThrow()
        }.getOrNull()
        profile?.getInbox()?.let { return OwnInbox(it, advertisedIn = null) }

        runCatching { rm.head(webId, webId) }.getOrNull()
            ?.let { inboxFromMetadata(it) }
            ?.let { return OwnInbox(it, advertisedIn = null) }

        profile?.let { p ->
            extendedProfileDocs(p).forEach { doc ->
                runCatching {
                    rm.read<WebId>(webId, doc).getOrThrow().getInbox()
                }.getOrNull()?.let { return OwnInbox(it, advertisedIn = doc) }
            }
        }
        return null
    }

    public suspend fun resolveInboxOf(targetWebId: String, asWebId: String): String? {
        val profile = runCatching {
            rm.readPublic<WebId>(targetWebId).getOrThrow()
        }.getOrNull()
        profile?.getInbox()?.let { return it }

        runCatching { rm.headPublic(targetWebId) }.getOrNull()
            ?.let { inboxFromMetadata(it) }
            ?.let { return it }

        profile?.let { p ->
            extendedProfileDocs(p).forEach { doc ->
                runCatching {
                    rm.readPublic<WebId>(doc).getOrThrow().getInbox()
                }.getOrNull()?.let { return it }
                runCatching {
                    rm.read<WebId>(asWebId, doc).getOrThrow().getInbox()
                }.getOrNull()?.let { return it }
            }
        }

        return null
    }

    /**
     * The inbox this library provisions for every account, `{storage}inbox/`, derived from the
     * target's public `pim:storage`. This is a guess, not a discovery: a WebID whose document is
     * read-only (Inrupt's `id.inrupt.com`) can only advertise its inbox in an extended profile,
     * and until that profile is public nobody else can read the link. The caller must treat a
     * failed POST to the guess as "no inbox", never as a refusal by an advertised inbox.
     */
    public suspend fun guessInboxOf(targetWebId: String): String? {
        val profile = runCatching {
            rm.readPublic<WebId>(targetWebId).getOrThrow()
        }.getOrNull() ?: return null
        val storage = profile.getStorages().firstOrNull() ?: return null
        return (if (storage.endsWith("/")) storage else "$storage/") + "inbox/"
    }

    private fun extendedProfileDocs(profile: WebId): List<String> =
        (profile.getPrimaryTopicDocuments() + profile.getRelatedResources()).distinct()

    private fun inboxFromMetadata(response: SolidResult<SolidMetadata>): String? =
        (response as? SolidResult.Success)?.value?.inboxUri
}
