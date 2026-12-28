package com.erfangholami.androidsolidservices.api.transport

import com.erfangholami.androidsolidservices.shared.http.HTTPHeaderName
import com.erfangholami.androidsolidservices.shared.http.SolidHeaders

/** @property uri the address of the request that this answer belongs to. */
internal class SolidRawResponse(
    override val statusCode: Int,
    override val headers: SolidHeaders,
    val bodyBytes: ByteArray,
    val uri: String,
) : HttpAnswer {
    val body: String by lazy { bodyBytes.decodeToString() }

    fun isSuccessful(): Boolean = statusCode in 200..299

    fun errorDetail(): String {
        val wwwAuth = headers.values(HTTPHeaderName.WWW_AUTHENTICATE).joinToString()
        if (wwwAuth.isNotEmpty()) return "$statusCode ($wwwAuth)"
        val excerpt = body.lineSequence().firstOrNull()?.take(200)?.trim().orEmpty()
        return if (excerpt.isEmpty()) statusCode.toString() else "$statusCode ($excerpt)"
    }

    override fun close(): Unit = Unit
}
