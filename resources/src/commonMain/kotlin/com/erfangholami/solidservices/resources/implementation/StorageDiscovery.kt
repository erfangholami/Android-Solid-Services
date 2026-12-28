package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read

@InternalSolidApi
public object StorageDiscovery {

    private const val MAX_ANCESTOR_WALK = 32

    public suspend fun discover(rm: SolidResourceManager, webId: String): String? = discoverAll(rm, webId).firstOrNull()

    /** Returns each storage that the profile names. When it names none, returns the storage that holds the profile. */
    public suspend fun discoverAll(rm: SolidResourceManager, webId: String): List<String> =
        profileStorages(rm, webId).ifEmpty { listOfNotNull(walkUpForStorage(rm, webId)) }

    private suspend fun profileStorages(rm: SolidResourceManager, webId: String): List<String> {
        val profile = rm.read<WebId>(webId, webId).getOrNull() ?: return emptyList()
        profile.getStorages().takeIf { it.isNotEmpty() }?.let { return it }
        (profile.getPrimaryTopicDocuments() + profile.getRelatedResources()).distinct().forEach { doc ->
            rm.read<WebId>(webId, doc).getOrNull()?.getStorages()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return emptyList()
    }

    private suspend fun walkUpForStorage(rm: SolidResourceManager, webId: String): String? {
        var current: String? = documentOf(webId)
        var guard = 0
        while (current != null && guard++ < MAX_ANCESTOR_WALK) {
            val uri = current
            val isStorage = rm.head(webId, uri).getOrNull()?.isStorage == true
            if (isStorage) return ensureTrailingSlash(uri)
            val parent = parentContainerOf(uri)
            if (parent == uri) break
            current = parent
        }
        return null
    }

    private fun documentOf(webId: String): String = webId.substringBefore('#')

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
