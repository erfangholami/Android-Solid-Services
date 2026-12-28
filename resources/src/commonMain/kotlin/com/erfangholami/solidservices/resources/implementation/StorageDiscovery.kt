package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read
import com.erfangholami.solidservices.resources.readProfile

@InternalSolidApi
public object StorageDiscovery {

    private const val MAX_ANCESTOR_WALK = 32

    public suspend fun discover(rm: SolidResourceManager, webId: String): String? = discoverAll(rm, webId).firstOrNull()

    /**
     * Returns each storage that the profile names. When it names none, returns the storage that holds the profile.
     *
     * The list is empty only when each document gave an answer. When a document did not answer, and no other document
     * leads to a storage, its error is thrown.
     */
    public suspend fun discoverAll(rm: SolidResourceManager, webId: String): List<String> {
        val profile = rm.read<WebId>(webId, webId).getOrElse { error ->
            if (error.isFinalAnswer) WebId(webId, emptyList()) else throw error.asException()
        }
        profile.getStorages().takeIf { it.isNotEmpty() }?.let { return it }

        val unanswered = mutableListOf<SolidError>()
        (profile.getPrimaryTopicDocuments() + profile.getRelatedResources()).distinct().forEach { document ->
            when (val read = rm.read<WebId>(webId, document)) {
                is SolidResult.Success -> read.value.getStorages().takeIf { it.isNotEmpty() }?.let { return it }
                is SolidResult.Failure -> if (!read.error.isFinalAnswer) unanswered += read.error
            }
        }
        storageAbove(rm, webId, webId, unanswered)?.let { return listOf(it) }
        unanswered.firstOrNull()?.let { throw it.asException() }
        return emptyList()
    }

    /**
     * Returns the storage of [ownerWebId], another person, as far as [viewerWebId] can see it: the first one that the
     * public profile names, or the one that holds the profile. No session of the owner is necessary.
     */
    public suspend fun discoverOf(rm: SolidResourceManager, ownerWebId: String, viewerWebId: String): String? {
        rm.readProfile(ownerWebId).getOrThrow().getStorages().firstOrNull()?.let { return ensureTrailingSlash(it) }

        val unanswered = mutableListOf<SolidError>()
        storageAbove(rm, viewerWebId, ownerWebId, unanswered)?.let { return it }
        unanswered.firstOrNull()?.let { throw it.asException() }
        return null
    }

    private suspend fun storageAbove(
        rm: SolidResourceManager,
        webId: String,
        profileUri: String,
        unanswered: MutableList<SolidError>,
    ): String? =
        generateSequence(profileUri.substringBefore('#'), ::parentContainerOf).take(MAX_ANCESTOR_WALK).firstOrNull { uri ->
            when (val head = rm.head(webId, uri)) {
                is SolidResult.Success -> head.value.isStorage
                is SolidResult.Failure -> {
                    if (!head.error.isFinalAnswer) unanswered += head.error
                    false
                }
            }
        }?.let(::ensureTrailingSlash)

    private fun ensureTrailingSlash(uri: String): String =
        if (uri.endsWith("/")) uri else "$uri/"

    private fun parentContainerOf(uri: String): String? {
        val trimmed = if (uri.endsWith("/")) uri.dropLast(1) else uri
        val schemeEnd = uri.indexOf("://")
        val lastSlash = trimmed.lastIndexOf('/')
        if (schemeEnd < 0 || lastSlash <= schemeEnd + 2) return null
        return trimmed.substring(0, lastSlash + 1)
    }
}
