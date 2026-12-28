package com.erfangholami.androidsolidservices.api.datamodule.typeindex

import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.implementation.StorageDiscovery
import com.erfangholami.androidsolidservices.api.resource.implementation.casUpdate
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.shared.http.HTTPAcceptType
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.Resource
import com.erfangholami.androidsolidservices.shared.model.typeindex.PrivateTypeIndex
import com.erfangholami.androidsolidservices.shared.model.typeindex.PublicTypeIndex
import com.erfangholami.androidsolidservices.shared.model.typeindex.SettingTypeIndex
import com.erfangholami.androidsolidservices.shared.rdf.patch.N3Patch
import com.erfangholami.androidsolidservices.shared.result.SolidErrorCode
import com.erfangholami.androidsolidservices.shared.result.SolidResult
import com.erfangholami.androidsolidservices.shared.vocab.Solid

internal object TypeIndexResolver {

    suspend fun getPrivateTypeIndex(
        resourceManager: SolidResourceManager,
        webIdString: String,
    ): PrivateTypeIndex =
        resourceManager.read<PrivateTypeIndex>(webIdString, resolveTypeIndexUri(resourceManager, webIdString, isPrivate = true)).getOrThrow()

    suspend fun getPublicTypeIndex(
        resourceManager: SolidResourceManager,
        webIdString: String,
    ): PublicTypeIndex =
        resourceManager.read<PublicTypeIndex>(webIdString, resolveTypeIndexUri(resourceManager, webIdString, isPrivate = false)).getOrThrow()

    suspend fun addInstance(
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

    suspend fun addInstanceContainer(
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

    suspend fun removeResource(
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
        val profile = resourceManager.read<WebId>(webIdString, webIdString).getOrThrow()
        profile.usableTypeIndex(resourceManager, webIdString, isPrivate)?.let { return it }
        val document = extendedProfile(resourceManager, webIdString, profile)
        document.usableTypeIndex(resourceManager, webIdString, isPrivate)?.let { return it }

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
    ): String? = typeIndex(isPrivate)?.takeIf {
        "//" !in it.substringAfter("://") || resourceManager.head(webIdString, it) is SolidResult.Success
    }

    private suspend fun findTypeIndexUri(
        resourceManager: SolidResourceManager,
        webIdString: String,
        isPrivate: Boolean,
    ): String? {
        val profile = resourceManager.read<WebId>(webIdString, webIdString).getOrThrow()
        return profile.usableTypeIndex(resourceManager, webIdString, isPrivate)
            ?: extendedProfile(resourceManager, webIdString, profile)
                .usableTypeIndex(resourceManager, webIdString, isPrivate)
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
