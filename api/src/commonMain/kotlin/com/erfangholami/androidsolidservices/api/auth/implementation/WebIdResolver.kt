package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.SolidSession
import com.erfangholami.androidsolidservices.api.transport.HttpExchange
import com.erfangholami.androidsolidservices.api.transport.SolidHttpClient
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.rdf.mergedWith
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.resourceClass
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.util.PlatformLog

/**
 * Reads the profile of a user (Solid WebID Profile).
 *
 * With a session, the credentials go only to the server of the WebID and to the storages of the user.
 */
internal class WebIdResolver {

    /**
     * The profile of a user.
     *
     * @property primary the document of the WebID. Only this document can say which provider confirms the
     *   identity.
     * @property merged [primary] with the documents that it names as its extension.
     */
    internal class Resolved(val primary: WebId, val merged: WebId)

    /**
     * Reads the document of [webId].
     *
     * @throws com.erfangholami.androidsolidservices.shared.result.SolidResultException when nobody can read it.
     */
    suspend fun read(webId: String, session: SolidSession? = null): WebId =
        Reader(webId, session).document(webId, isOwn = true).getOrThrow()

    /** Does the same as [read], and also reads the extended profile. It ignores a problem of the extended profile. */
    suspend fun readWithExtendedProfiles(webId: String, session: SolidSession?): Resolved {
        val reader = Reader(webId, session)
        val primary = reader.document(webId, isOwn = true).getOrThrow()
        val origins = (primary.getStorages() + webId).mapNotNull { addressOf(it).getOrNull() }
        val extensions = extensionsOf(primary, webId).mapNotNull { document ->
            val address = addressOf(document).getOrNull()
            val isOwn = address != null && origins.any { HttpExchange.sameOrigin(it, address) }
            val result = reader.document(document, isOwn)
            result.errorOrNull()?.let { PlatformLog.warning(TAG, "Cannot read a document of the extended profile: ${it.code}") }
            result.getOrNull()
        }
        if (extensions.isEmpty()) return Resolved(primary, primary)
        val merged = WebId(
            primary.getIdentifier(),
            primary.getContentType(),
            extensions.fold(primary.getAllQuads()) { quads, document -> quads.mergedWith(document.getAllQuads()) },
            primary.getHeaders(),
        )
        return Resolved(primary, merged)
    }

    private fun extensionsOf(primary: WebId, webId: String): List<String> =
        (primary.getPrimaryTopicDocuments() + primary.getRelatedResources())
            .map { it.substringBefore('#') }
            .distinct()
            .filter { it != webId.substringBefore('#') }
            .take(MAX_EXTENDED_PROFILE_DOCS)

    private class Reader(private val webId: String, private val session: SolidSession?) {

        private val client = SolidHttpClient(session)

        suspend fun document(uri: String, isOwn: Boolean): SolidResult<WebId> {
            val hasCredentials = isOwn && session?.hasValidToken(webId) == true
            return if (hasCredentials) client.get(webId, uri, resourceClass<WebId>()) else client.getPublic(uri, resourceClass())
        }
    }

    private companion object {
        const val TAG = "WebIdResolver"
        const val MAX_EXTENDED_PROFILE_DOCS = 3
    }
}
