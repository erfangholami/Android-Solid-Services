package com.erfangholami.androidsolidservices.shared.model.resource

import kotlin.reflect.KClass

/**
 * Names the type of the resource that a read gives back.
 *
 * On Android, this is `java.lang.Class`, thus a caller there passes `WebId::class.java`. Code for all
 * platforms calls [resourceClass], or uses a function with a type parameter such as `read<WebId>(…)`.
 */
public expect class ResourceClass<T : Any>

/** The Kotlin class behind this name. */
public expect val <T : Any> ResourceClass<T>.type: KClass<T>

/** Returns the [ResourceClass] of [T]. */
public expect inline fun <reified T : Any> resourceClass(): ResourceClass<T>
