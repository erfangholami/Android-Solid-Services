package com.erfangholami.solidservices.core.concurrent

import com.erfangholami.solidservices.core.InternalSolidApi
import kotlin.concurrent.Volatile

/** Holds the one instance of a class that all callers with the same key share. */
@InternalSolidApi
public class SingleInstance<T : Any> {

    private class Entry<T>(val key: List<Any?>, val value: T)

    private val lock = Lock()

    @Volatile
    private var entry: Entry<T>? = null

    /**
     * Returns the instance for [key]. When there is none, [create] makes it.
     *
     * The instance for an earlier key is forgotten. Thus a caller with the session of a second user never gets
     * an instance that works in the name of the first user.
     */
    public fun getOrCreate(vararg key: Any?, create: () -> T): T {
        val wanted = key.asList()
        return instanceFor(wanted) ?: lock.withLock {
            instanceFor(wanted) ?: create().also { entry = Entry(wanted, it) }
        }
    }

    private fun instanceFor(key: List<Any?>): T? = entry?.takeIf { it.key == key }?.value
}
