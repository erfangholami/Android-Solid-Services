package com.erfangholami.solidservices.notifications.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.result.getOrNullIfMissing
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.implementation.pathInside
import com.erfangholami.solidservices.resources.read
import com.erfangholami.solidservices.resources.readPublic

/**
 * An inbox found for the caller's own WebID, and the extended-profile document that advertises
 * it — `null` when the WebID document itself, or a `Link` header on it, carried the link.
 */
@InternalSolidApi
public data class OwnInbox(val uri: String, val advertisedIn: String?)

/**
 * Finds the inbox of a person.
 *
 * `null` means that the person has no inbox. When the profile does not answer, its error is thrown, because then the
 * library does not know. A link to a document of another place can be dead for ever, thus such a document counts only
 * when it answers.
 */
@InternalSolidApi
public class InboxDiscovery(private val rm: SolidResourceManager) {

    public suspend fun resolveOwnInbox(webId: String): String? = resolveOwnInboxDetailed(webId)?.uri

    public suspend fun resolveOwnInboxDetailed(webId: String): OwnInbox? {
        val read = rm.read<WebId>(webId, webId)
        read.getOrNull()?.getInbox()?.let { return OwnInbox(it, advertisedIn = null) }
        rm.head(webId, webId).getOrNull()?.inboxUri?.let { return OwnInbox(it, advertisedIn = null) }

        val profile = read.getOrNullIfMissing() ?: return null
        extendedProfileDocs(profile).forEach { document ->
            val linked = rm.read<WebId>(webId, document)
            val isOwn = profile.getStorages().any { pathInside(it, document) != null }
            val inbox = (if (isOwn) linked.getOrNullIfMissing() else linked.getOrNull())?.getInbox()
            if (inbox != null) return OwnInbox(inbox, advertisedIn = document)
        }
        return null
    }

    public suspend fun resolveInboxOf(targetWebId: String, asWebId: String): String? {
        val read = rm.readPublic<WebId>(targetWebId)
        read.getOrNull()?.getInbox()?.let { return it }
        rm.headPublic(targetWebId).getOrNull()?.inboxUri?.let { return it }

        val profile = read.getOrElse { error -> if (error.isFinalAnswer) return null else throw error.asException() }
        extendedProfileDocs(profile).forEach { document ->
            rm.readPublic<WebId>(document).getOrNull()?.getInbox()?.let { return it }
            rm.read<WebId>(asWebId, document).getOrNull()?.getInbox()?.let { return it }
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
        val profile = rm.readPublic<WebId>(targetWebId).getOrNull() ?: return null
        val storage = profile.getStorages().firstOrNull() ?: return null
        return (if (storage.endsWith("/")) storage else "$storage/") + "inbox/"
    }

    private fun extendedProfileDocs(profile: WebId): List<String> =
        (profile.getPrimaryTopicDocuments() + profile.getRelatedResources()).distinct()
}
