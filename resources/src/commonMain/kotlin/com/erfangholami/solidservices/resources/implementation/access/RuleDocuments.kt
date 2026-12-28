package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.http.HTTPAcceptType
import com.erfangholami.solidservices.core.rdf.SolidRdf
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.SolidResultException
import com.erfangholami.solidservices.http.implementation.FreshReads
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.resources.SolidResourceManager
import kotlinx.coroutines.withContext

private const val MAX_WRITE_ATTEMPTS = 3

internal suspend fun changeRules(change: suspend () -> Unit): Unit = withContext(FreshReads) {
    repeat(MAX_WRITE_ATTEMPTS - 1) {
        try {
            return@withContext change()
        } catch (e: SolidResultException) {
            if (e.error !is SolidError.StaleAcl) throw e
        }
    }
    change()
}

internal suspend fun SolidResourceManager.writeRules(webId: String, uri: String, rules: List<RdfQuad>, ifMatch: String?) {
    val result = putRaw(
        webId = webId,
        uri = uri,
        contentType = HTTPAcceptType.N_TRIPLES,
        body = SolidRdf.formats.write(rules, HTTPAcceptType.N_TRIPLES).encodeToByteArray(),
        ifMatch = ifMatch,
        linkHeader = null,
    )
    if (result is SolidResult.Failure) {
        val isStale = result.error.code == SolidErrorCode.PRECONDITION_FAILED
        throw (if (isStale) SolidError.StaleAcl(uri) else result.error).asException()
    }
}
