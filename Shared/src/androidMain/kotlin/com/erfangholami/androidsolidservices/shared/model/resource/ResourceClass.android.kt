package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.http.SolidHeaders
import com.erfangholami.androidsolidservices.shared.io.InputStream
import kotlin.reflect.KClass

public actual typealias ResourceClass<T> = Class<T>

public actual val <T : Any> ResourceClass<T>.type: KClass<T> get() = kotlin

public actual inline fun <reified T : Any> resourceClass(): ResourceClass<T> = T::class.java

internal actual fun <T : Any> factoryFromConstructor(clazz: ResourceClass<T>): ResourceFactory<T>? =
    if (RDFResource::class.java.isAssignableFrom(clazz)) rdfFactory(clazz) else fileFactory(clazz)

private fun <T : Any> rdfFactory(clazz: Class<T>): ResourceFactory<T> =
    ResourceFactory.Rdf { identifier, contentType, quads, headers ->
        clazz.getConstructor(TEXT, TEXT, List::class.java, HEADERS).newInstance(identifier, contentType, quads, headers)
    }

private fun <T : Any> fileFactory(clazz: Class<T>): ResourceFactory<T> =
    ResourceFactory.File { identifier, contentType, body, headers ->
        clazz.constructorOrNull(TEXT, TEXT, STREAM, HEADERS)?.newInstance(identifier, contentType, body, headers)
            ?: clazz.constructorOrNull(TEXT, TEXT, HEADERS, STREAM)?.newInstance(identifier, contentType, headers, body)
            ?: clazz.getConstructor(TEXT, TEXT, STREAM).newInstance(identifier, contentType, body)
    }

private fun <T : Any> Class<T>.constructorOrNull(vararg parameters: Class<*>) =
    try {
        getConstructor(*parameters)
    } catch (_: NoSuchMethodException) {
        null
    }

private val TEXT = String::class.java
private val HEADERS = SolidHeaders::class.java
private val STREAM = InputStream::class.java
