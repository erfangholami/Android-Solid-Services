package com.erfangholami.solidservices.http.implementation

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.http.HTTPHeaderName
import com.erfangholami.solidservices.core.http.SolidHeaders

/** @property uri the address of the request that this answer belongs to. */
@InternalSolidApi
public class SolidRawResponse(
    override val statusCode: Int,
    override val headers: SolidHeaders,
    public val bodyBytes: ByteArray,
    public val uri: String,
) : HttpAnswer {
    public val body: String by lazy { bodyBytes.decodeToString() }

    public fun isSuccessful(): Boolean = statusCode in 200..299

    public fun errorDetail(): String {
        val wwwAuth = headers.values(HTTPHeaderName.WWW_AUTHENTICATE).joinToString()
        if (wwwAuth.isNotEmpty()) return "$statusCode ($wwwAuth)"
        val excerpt = body.lineSequence().firstOrNull()?.take(200)?.trim().orEmpty()
        return if (excerpt.isEmpty()) statusCode.toString() else "$statusCode ($excerpt)"
    }

    override fun close(): Unit = Unit
}
