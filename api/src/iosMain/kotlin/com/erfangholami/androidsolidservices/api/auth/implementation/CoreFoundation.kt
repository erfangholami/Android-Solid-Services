package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRetain

/** Runs [block], and then releases the objects that it owns. */
internal inline fun <T> withCoreFoundation(block: CoreFoundationScope.() -> T): T {
    val scope = CoreFoundationScope()
    try {
        return scope.block()
    } finally {
        scope.release()
    }
}

/** Owns objects of CoreFoundation. Kotlin does not release them by itself. */
@OptIn(ExperimentalForeignApi::class)
internal class CoreFoundationScope {

    private val objects = mutableListOf<CFTypeRef>()

    /** Takes over an object that the caller of a `Create` or `Copy` function must release. */
    fun <T : CPointed> CPointer<T>?.owned(): CPointer<T>? = also { if (it != null) objects += it }

    fun dataOf(bytes: ByteArray): CFDataRef? {
        if (bytes.isEmpty()) return CFDataCreate(null, null, 0).owned()
        return bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.convert()) }.owned()
    }

    /** Returns [value] as an object of CoreFoundation: a text as `CFString`, a number as `CFNumber`. */
    fun bridged(value: Any): CFTypeRef? = CFBridgingRetain(value).owned()

    /** Returns a dictionary with each of [entries] that has a value. */
    fun dictionaryOf(vararg entries: Pair<CFStringRef?, CFTypeRef?>): CFDictionaryRef? {
        val dictionary = CFDictionaryCreateMutable(
            allocator = null,
            capacity = 0,
            keyCallBacks = kCFTypeDictionaryKeyCallBacks.ptr,
            valueCallBacks = kCFTypeDictionaryValueCallBacks.ptr,
        ).owned()
        entries.forEach { (key, value) -> if (value != null) CFDictionaryAddValue(dictionary, key, value) }
        return dictionary
    }

    fun release(): Unit = objects.asReversed().forEach { CFRelease(it) }
}

@OptIn(ExperimentalForeignApi::class)
internal fun CFDataRef.toByteArray(): ByteArray {
    val size = CFDataGetLength(this).toInt()
    return if (size == 0) ByteArray(0) else requireNotNull(CFDataGetBytePtr(this)).readBytes(size)
}
