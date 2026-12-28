package com.erfangholami.solidservices.core.concurrent

import com.erfangholami.solidservices.core.InternalSolidApi
import java.util.concurrent.locks.ReentrantLock

@InternalSolidApi
public actual class Lock {

    private val delegate = ReentrantLock()

    public actual fun acquire(): Unit = delegate.lock()

    public actual fun release(): Unit = delegate.unlock()
}
