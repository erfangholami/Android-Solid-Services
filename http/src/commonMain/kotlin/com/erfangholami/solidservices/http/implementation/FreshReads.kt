package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import kotlin.coroutines.CoroutineContext

/**
 * With this element in the context of a coroutine, each read asks the server. The client then uses an answer
 * from its cache only when the server says that it is still valid.
 *
 * Use it for a read whose result decides about a write without a condition.
 */
@InternalSolidApi
public object FreshReads : CoroutineContext.Element, CoroutineContext.Key<FreshReads> {
    override val key: CoroutineContext.Key<FreshReads> get() = this
}
