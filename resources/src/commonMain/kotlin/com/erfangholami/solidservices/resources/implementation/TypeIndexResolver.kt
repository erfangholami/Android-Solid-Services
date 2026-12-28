package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.profile.WebId
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.getOrNullIfMissing
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.core.typeindex.PrivateTypeIndex
import com.erfangholami.solidservices.core.typeindex.PublicTypeIndex
import com.erfangholami.solidservices.core.typeindex.SettingTypeIndex
import com.erfangholami.solidservices.core.vocab.Solid
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read

@InternalSolidApi
public object TypeIndexResolver {

    public suspend fun getPrivateTypeIndex(
        resourceManager: SolidResourceManager,
        webIdString: String,
    ): PrivateTypeIndex =
        resourceManager.read<PrivateTypeIndex>(webIdString, resolveTypeIndexUri(resourceManager, webIdString, isPrivate = true)).getOrThrow()

    public suspend fun getPublicTypeIndex(
        resourceManager: SolidResourceManager,
        webIdString: String,
    ): PublicTypeIndex =
        resourceManager.read<PublicTypeIndex>(webIdString, resolveTypeIndexUri(resourceManager, webIdString, isPrivate = false)).getOrThrow()

    /**
     * The addresses that the private or the public type index of the user has for [forClass].
     *
     * This function only reads. It is empty when the profile has no link to such an index.
     */
    public suspend fun instancesOf(
        resourceManager: SolidResourceManager,
        webIdString: String,
        forClass: String,
        isPrivate: Boolean,
    ): List<String> {
        val uri = findTypeIndexUri(resourceManager, webIdString, isPrivate) ?: return emptyList()
        val index: SolidResult<SettingTypeIndex> =
            if (isPrivate) resourceManager.read<PrivateTypeIndex>(webIdString, uri)
            else resourceManager.read<PublicTypeIndex>(webIdString, uri)
        return index.getOrThrow().getInstances(forClass)
    }

    public suspend fun addInstance(
        resourceManager: SolidResourceManager,
        webIdString: String,
        forClass: String,
        instanceUri: String,
        isPrivate: Boolean,
    ) {
        val indexUri = resolveTypeIndexUri(resourceManager, webIdString, isPrivate)
        mutate(resourceManager, webIdString, indexUri, isPrivate) { index ->
            if (instanceUri in index.getInstances(forClass)) false
            else index.addInstance(forClass, instanceUri).let { true }
        }
    }

    public suspend fun addInstanceContainer(
        resourceManager: SolidResourceManager,
        webIdString: String,
        forClass: String,
        containerUri: String,
        isPrivate: Boolean,
    ) {
        val indexUri = resolveTypeIndexUri(resourceManager, webIdString, isPrivate)
        mutate(resourceManager, webIdString, indexUri, isPrivate) { index ->
            if (containerUri in index.getInstanceContainers(forClass)) false
            else index.addInstanceContainer(forClass, containerUri).let { true }
        }
    }

    public suspend fun removeResource(
        resourceManager: SolidResourceManager,
        webIdString: String,
        resourceUri: String,
    ) {
        val drop: (SettingTypeIndex) -> Boolean = { index ->
            if (!index.containsResource(resourceUri)) false
            else index.removeResource(resourceUri).let { true }
        }

        findTypeIndexUri(resourceManager, webIdString, isPrivate = true)?.let { uri ->
            var removed = false
            mutate(resourceManager, webIdString, uri, isPrivate = true) { index ->
                drop(index).also { removed = removed || it }
            }
            if (removed) return
        }

        findTypeIndexUri(resourceManager, webIdString, isPrivate = false)?.let { uri ->
            mutate(resourceManager, webIdString, uri, isPrivate = false, change = drop)
        }
    }

    private suspend fun mutate(
        resourceManager: SolidResourceManager,
        webIdString: String,
        indexUri: String,
        isPrivate: Boolean,
        change: (SettingTypeIndex) -> Boolean,
    ) {
        if (isPrivate) {
            resourceManager.casUpdate(
                webId = webIdString,
                read = { resourceManager.read<PrivateTypeIndex>(webIdString, indexUri) },
                mutate = change,
            ).getOrThrow()
        } else {
            resourceManager.casUpdate(
                webId = webIdString,
                read = { resourceManager.read<PublicTypeIndex>(webIdString, indexUri) },
                mutate = change,
            ).getOrThrow()
        }
    }

    private suspend fun resolveTypeIndexUri(
        resourceManager: SolidResourceManager,
        webIdString: String,
        isPrivate: Boolean,
    ): String {
        findTypeIndexUri(resourceManager, webIdString, isPrivate)?.let { return it }

        val profile = resourceManager.read<WebId>(webIdString, webIdString).getOrThrow()
        val document = extendedProfile(resourceManager, webIdString, profile)
        val brokenLink = document.typeIndex(isPrivate)
        val storage = resolveStorage(resourceManager, webIdString, profile)
        if (isPrivate) document.setPrivateTypeIndex(webIdString, storage)
        else document.setPublicTypeIndex(webIdString, storage)
        val indexUri = requireNotNull(document.typeIndex(isPrivate))

        ensureContainer(resourceManager, webIdString, indexUri)
        createIfAbsent(
            resourceManager,
            webIdString,
            if (isPrivate) PrivateTypeIndex(indexUri, HTTPAcceptType.JSON_LD, null, null)
            else PublicTypeIndex(indexUri, HTTPAcceptType.JSON_LD, null, null),
        )
        val predicate = if (isPrivate) Solid.PRIVATE_TYPE_INDEX else Solid.PUBLIC_TYPE_INDEX
        val patch = N3Patch.build {
            brokenLink?.let { delete(webIdString, predicate, it) }
            insert(webIdString, predicate, indexUri)
        }
        resourceManager.patch(webIdString, document.getIdentifier(), patch).getOrThrow()
        return indexUri
    }

    private fun WebId.typeIndex(isPrivate: Boolean): String? =
        if (isPrivate) getPrivateTypeIndex() else getPublicTypeIndex()

    private suspend fun WebId.usableTypeIndex(
        resourceManager: SolidResourceManager,
        webIdString: String,
        isPrivate: Boolean,
    ): String? {
        val uri = typeIndex(isPrivate) ?: return null
        if ("//" !in uri.substringAfter("://")) return uri
        val error = resourceManager.head(webIdString, uri).errorOrNull() ?: return uri
        return if (error.isFinalAnswer) null else throw error.asException()
    }

    private suspend fun findTypeIndexUri(
        resourceManager: SolidResourceManager,
        webIdString: String,
        isPrivate: Boolean,
    ): String? {
        val profile = resourceManager.read<WebId>(webIdString, webIdString).getOrThrow()
        profile.usableTypeIndex(resourceManager, webIdString, isPrivate)?.let { return it }
        val extended = extendedProfile(resourceManager, webIdString, profile)
        extended.usableTypeIndex(resourceManager, webIdString, isPrivate)?.let { return it }
        if (!isPrivate) return null
        return preferences(resourceManager, webIdString, listOf(profile, extended))
            ?.usableTypeIndex(resourceManager, webIdString, isPrivate = true)
    }

    private suspend fun preferences(
        resourceManager: SolidResourceManager,
        webIdString: String,
        profiles: List<WebId>,
    ): WebId? {
        val uri = profiles.firstNotNullOfOrNull { it.getPreferencesFile() } ?: return null
        val document = resourceManager.read<WebId>(webIdString, uri)
        val isOwn = profiles.flatMap { it.getStorages() }.any { pathInside(it, uri) != null }
        return if (isOwn) document.getOrNullIfMissing() else document.getOrNull()
    }

    private suspend fun extendedProfile(
        resourceManager: SolidResourceManager,
        webIdString: String,
        profile: WebId,
    ): WebId = resourceManager.read<WebId>(webIdString, profile.getPrimaryTopicDocuments().firstOrNull() ?: webIdString).getOrThrow()

    private suspend fun <T : Resource> createIfAbsent(
        resourceManager: SolidResourceManager,
        webIdString: String,
        index: T,
    ) {
        when (val response = resourceManager.create(webIdString, index)) {
            is SolidResult.Success -> Unit
            is SolidResult.Failure ->
                if (response.error.code != SolidErrorCode.CONFLICT) response.getOrThrow()
        }
    }

    private suspend fun resolveStorage(
        resourceManager: SolidResourceManager,
        webIdString: String,
        profile: WebId,
    ): String =
        profile.getStorages().firstOrNull()
            ?: StorageDiscovery.discover(resourceManager, webIdString)
            ?: error("No pim:storage could be discovered for $webIdString")

    private suspend fun ensureContainer(
        resourceManager: SolidResourceManager,
        ownerWebId: String,
        resourceUri: String,
    ) {
        val containerUri = resourceUri.substringBeforeLast('/') + "/"
        resourceManager.ensureContainer(ownerWebId, containerUri).getOrThrow()
    }
}
