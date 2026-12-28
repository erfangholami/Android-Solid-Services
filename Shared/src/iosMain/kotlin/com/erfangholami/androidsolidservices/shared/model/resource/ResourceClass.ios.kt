package com.erfangholami.androidsolidservices.shared.model.resource

import kotlin.reflect.KClass

/** @property kotlin the Kotlin class of the resource type. */
public actual class ResourceClass<T : Any>(public val kotlin: KClass<T>) {

    override fun equals(other: Any?): Boolean = other is ResourceClass<*> && other.kotlin == kotlin

    override fun hashCode(): Int = kotlin.hashCode()

    override fun toString(): String = kotlin.toString()
}

public actual val <T : Any> ResourceClass<T>.type: KClass<T> get() = kotlin

public actual inline fun <reified T : Any> resourceClass(): ResourceClass<T> = ResourceClass(T::class)

internal actual fun <T : Any> factoryFromConstructor(clazz: ResourceClass<T>): ResourceFactory<T>? = null
