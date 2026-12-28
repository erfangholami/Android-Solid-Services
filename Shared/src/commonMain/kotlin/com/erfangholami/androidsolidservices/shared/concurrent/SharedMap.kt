package com.erfangholami.androidsolidservices.shared.concurrent

import com.erfangholami.androidsolidservices.shared.InternalSolidApi

/** A map that more than one thread can use at the same time. */
@InternalSolidApi
public class SharedMap<K : Any, V : Any> {

    private val lock = Lock()
    private val entries = HashMap<K, V>()

    /** Returns the value for [key], or `null` when there is none. */
    public operator fun get(key: K): V? = lock.withLock { entries[key] }

    /** Stores [value] for [key]. */
    public operator fun set(key: K, value: V) {
        lock.withLock { entries[key] = value }
    }

    /** Returns the value for [key]. When there is none, it stores and returns the result of [create]. */
    public fun getOrPut(key: K, create: () -> V): V = lock.withLock { entries.getOrPut(key, create) }

    /** Stores [value] when there is no value for [key]. Returns the value that was there before, or `null`. */
    public fun putIfAbsent(key: K, value: V): V? = lock.withLock {
        entries[key] ?: run {
            entries[key] = value
            null
        }
    }

    /** Removes [key]. Returns the value that it had, or `null`. */
    public fun remove(key: K): V? = lock.withLock { entries.remove(key) }

    /** Removes [key] when its value is [value], and in other cases changes nothing. */
    public fun remove(key: K, value: V): Unit = lock.withLock {
        if (entries[key] === value) entries.remove(key)
    }

    /** Removes all entries. Returns the values that they had. */
    public fun clear(): List<V> = lock.withLock { entries.values.toList().also { entries.clear() } }
}
