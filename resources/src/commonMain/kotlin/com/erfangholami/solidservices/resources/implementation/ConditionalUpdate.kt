package com.erfangholami.solidservices.resources.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.util.getETag
import com.erfangholami.solidservices.core.util.getLastModified
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlinx.coroutines.delay
import kotlin.random.Random

private const val DEFAULT_CAS_ATTEMPTS = 4
private const val CAS_BACKOFF_MS = 60L
private const val CAS_JITTER_MS = 120L

@InternalSolidApi
public suspend fun <T : Resource> SolidResourceManager.casUpdate(
    webId: String,
    maxAttempts: Int = DEFAULT_CAS_ATTEMPTS,
    read: suspend () -> SolidResult<T>,
    mutate: (T) -> Boolean,
): SolidResult<T> {
    var attempt = 1
    while (true) {
        val resource = when (val r = read()) {
            is SolidResult.Success -> r.value
            is SolidResult.Failure -> return r
        }
        if (!mutate(resource)) return SolidResult.Success(resource)
        val headers = resource.getHeaders()
        val ifMatch = headers.getETag()
        val ifUnmodifiedSince = if (ifMatch == null) headers.getLastModified() else null
        when (val write = update(webId, resource, ifMatch = ifMatch, ifUnmodifiedSince = ifUnmodifiedSince)) {
            is SolidResult.Success -> return write
            is SolidResult.Failure -> {
                val retryable = write.error.code == SolidErrorCode.PRECONDITION_FAILED &&
                    attempt < maxAttempts
                if (!retryable) return write
                attempt++
                delay(CAS_BACKOFF_MS * attempt + Random.nextLong(CAS_JITTER_MS))
            }
        }
    }
}
