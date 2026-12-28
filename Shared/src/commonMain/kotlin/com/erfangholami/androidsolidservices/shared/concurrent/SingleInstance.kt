package com.erfangholami.androidsolidservices.shared.concurrent

import com.erfangholami.androidsolidservices.shared.InternalSolidApi
import kotlin.concurrent.Volatile

/** Holds the one instance of a class that all callers share. */
@InternalSolidApi
public class SingleInstance<T : Any> {

    private val lock = Lock()

    @Volatile
    private var value: T? = null

    /** Returns the instance. When there is none, or when [isUsable] refuses it, [create] makes a new one. */
    public fun getOrCreate(isUsable: (T) -> Boolean = { true }, create: () -> T): T =
        value?.takeIf(isUsable) ?: lock.withLock {
            value?.takeIf(isUsable) ?: create().also { value = it }
        }

    /** Forgets the instance. The next call of [getOrCreate] makes a new one. */
    public fun reset() {
        value = null
    }
}
