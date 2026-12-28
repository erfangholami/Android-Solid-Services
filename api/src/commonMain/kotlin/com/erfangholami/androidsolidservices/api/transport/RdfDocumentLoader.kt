package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.rdf.Iri
import com.erfangholami.androidsolidservices.rdf.RdfDocumentRequiredException
import com.erfangholami.androidsolidservices.rdf.RdfDocumentSource
import com.erfangholami.androidsolidservices.shared.http.HTTPHeaderName
import com.erfangholami.androidsolidservices.shared.util.IriUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class RdfDocumentLoader(private val fetch: suspend (uri: String, accept: String) -> SolidRawResponse) {

    suspend fun <T> read(parse: (RdfDocumentSource) -> T): T {
        val loaded = HashMap<String, String>()
        while (true) {
            try {
                return parse(RdfDocumentSource { iri -> loaded[iri] ?: cache.value[iri] })
            } catch (missing: RdfDocumentRequiredException) {
                if (missing.iri in loaded || loaded.size >= MAX_DOCUMENTS) throw missing
                loaded[missing.iri] = load(missing)
            }
        }
    }

    private suspend fun load(missing: RdfDocumentRequiredException): String {
        var uri = secureUri(missing.iri) ?: throw missing
        repeat(MAX_ALTERNATES + 1) {
            val response = fetch(uri, ACCEPT)
            if (!response.isSuccessful() || !response.isAcceptable()) throw missing
            val alternate = response.jsonLdAlternate()
            if (alternate == null) {
                remember(missing.iri, response.body)
                return response.body
            }
            uri = secureUri(IriUtils.resolve(response.uri, alternate)) ?: throw missing
        }
        throw missing
    }

    private fun SolidRawResponse.isAcceptable(): Boolean = isSecure(uri) && bodyBytes.size <= MAX_SIZE

    private fun SolidRawResponse.jsonLdAlternate(): String? {
        val type = headers[HTTPHeaderName.CONTENT_TYPE].orEmpty().substringBefore(';').trim()
        if (type.endsWith("json", ignoreCase = true)) return null
        return headers.values(HTTPHeaderName.LINK)
            .flatMap { it.split(LINK_SEPARATOR) }
            .firstOrNull { ALTERNATE.containsMatchIn(it) && JSON_LD.containsMatchIn(it) }
            ?.substringAfter('<')
            ?.substringBefore('>')
    }

    private fun secureUri(iri: String): String? {
        val address = if (iri.startsWith("http://")) "$HTTPS${iri.removePrefix("http")}" else iri
        return addressOf(address).getOrNull()?.takeIf(::isSecure)
    }

    private fun isSecure(address: String): Boolean = Iri.parse(address).scheme == HTTPS

    private fun remember(iri: String, text: String) = cache.update { known ->
        (known - iri + (iri to text)).entries.toList().takeLast(MAX_CACHED).associate { it.toPair() }
    }

    internal companion object {
        const val ACCEPT = "application/ld+json, application/json;q=0.9"
        const val MAX_DOCUMENTS = 16
        const val MAX_SIZE = 1024 * 1024
        private const val MAX_ALTERNATES = 2
        private const val MAX_CACHED = 32
        private const val HTTPS = "https"
        private val LINK_SEPARATOR = Regex(",(?=\\s*<)")
        private val ALTERNATE = Regex(";\\s*rel=\"?alternate\"?")
        private val JSON_LD = Regex(";\\s*type=\"?application/ld\\+json\"?")
        private val cache = MutableStateFlow<Map<String, String>>(emptyMap())

        fun resetForTest() {
            cache.value = emptyMap()
        }
    }
}
