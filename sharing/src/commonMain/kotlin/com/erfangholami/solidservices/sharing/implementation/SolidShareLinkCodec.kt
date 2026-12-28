package com.erfangholami.solidservices.sharing.implementation

import com.erfangholami.solidservices.core.util.decodeEscapesOrNull
import com.erfangholami.solidservices.core.util.encodeQueryValue
import com.erfangholami.solidservices.http.implementation.addressOf
import com.erfangholami.solidservices.rdf.Iri
import com.erfangholami.solidservices.sharing.ShareLinkCodec
import com.erfangholami.solidservices.sharing.model.ParsedShareLink
import com.erfangholami.solidservices.sharing.model.SOLID_SHARE_URI_SCHEME

internal object SolidShareLinkCodec : ShareLinkCodec {

    private const val HTTPS_LINK_BASE = "https://solidshare.app/s"
    private const val PARAM_RESOURCE = "resource"
    private const val PARAM_OWNER = "owner"
    private const val PARAM_TYPE = "type"

    override fun deepLink(resourceUri: String, ownerWebId: String?, resourceType: String?): String = buildString {
        append("$HTTPS_LINK_BASE?$PARAM_RESOURCE=").append(encodeQueryValue(resourceUri))
        if (!ownerWebId.isNullOrBlank()) append("&$PARAM_OWNER=").append(encodeQueryValue(ownerWebId))
        if (!resourceType.isNullOrBlank()) append("&$PARAM_TYPE=").append(encodeQueryValue(resourceType))
    }

    override fun parse(deepLink: String): ParsedShareLink? {
        val recognized = deepLink.startsWith(HTTPS_LINK_BASE) ||
                deepLink.startsWith("$SOLID_SHARE_URI_SCHEME://")
        if (!recognized) return null
        val parameters = parametersOf(deepLink)
        return ParsedShareLink(
            resourceUri = parameters[PARAM_RESOURCE] ?: return null,
            ownerWebId = parameters[PARAM_OWNER]?.takeIf { it.isNotBlank() },
            resourceType = parameters[PARAM_TYPE]?.takeIf { it.isNotBlank() },
        )
    }

    override fun bareUrl(resourceUri: String): String = addressOf(resourceUri).getOrDefault(resourceUri)

    private fun parametersOf(link: String): Map<String, String> = Iri.parse(link).query.orEmpty()
        .split('&')
        .reversed()
        .associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }

    private fun decode(text: String): String = text.replace('+', ' ').let { decodeEscapesOrNull(it) ?: it }
}
