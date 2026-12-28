package com.erfangholami.androidsolidservices.shared.concurrent

import com.erfangholami.androidsolidservices.shared.InternalSolidApi

/** A lock for short, synchronous work. The thread that holds it can take it again. */
@InternalSolidApi
public expect class Lock() {

    /** Takes the lock, or waits until it is free. */
    public fun acquire()

    /** Gives the lock back. */
    public fun release()
}

/** Runs [block] while the current thread holds this lock. */
@InternalSolidApi
public inline fun <T> Lock.withLock(block: () -> T): T {
    acquire()
    try {
        return block()
    } finally {
        release()
    }
}
