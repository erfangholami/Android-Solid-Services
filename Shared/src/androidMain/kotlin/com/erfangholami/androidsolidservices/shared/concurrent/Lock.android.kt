package com.erfangholami.androidsolidservices.shared.concurrent

import com.erfangholami.androidsolidservices.shared.InternalSolidApi
import java.util.concurrent.locks.ReentrantLock

@InternalSolidApi
public actual class Lock {

    private val delegate = ReentrantLock()

    public actual fun acquire(): Unit = delegate.lock()

    public actual fun release(): Unit = delegate.unlock()
}
