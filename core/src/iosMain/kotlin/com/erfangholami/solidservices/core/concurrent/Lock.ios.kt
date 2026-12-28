package com.erfangholami.solidservices.core.concurrent

import com.erfangholami.solidservices.core.InternalSolidApi
import platform.Foundation.NSRecursiveLock

@InternalSolidApi
public actual class Lock {

    private val delegate = NSRecursiveLock()

    public actual fun acquire(): Unit = delegate.lock()

    public actual fun release(): Unit = delegate.unlock()
}
