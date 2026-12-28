package com.erfangholami.androidsolidservices.api.resource

import com.erfangholami.androidsolidservices.shared.model.resource.Resource
import com.erfangholami.androidsolidservices.shared.model.resource.resourceClass
import com.erfangholami.androidsolidservices.shared.result.SolidResult

/**
 * Reads with a type parameter, so callers write `rm.read<WebId>(webId, uri)` on each platform.
 * They call the function of [SolidResourceManager] that takes the type as an argument.
 */

/** Reads the resource at [uri] as a [T]. See [SolidResourceManager.read]. */
public suspend inline fun <reified T : Resource> SolidResourceManager.read(
    webId: String,
    uri: String,
): SolidResult<T> = read(webId, uri, resourceClass<T>())

/** Reads the public resource at [uri] as a [T]. See [SolidResourceManager.readPublic]. */
public suspend inline fun <reified T : Resource> SolidResourceManager.readPublic(
    uri: String,
): SolidResult<T> = readPublic(uri, resourceClass<T>())
