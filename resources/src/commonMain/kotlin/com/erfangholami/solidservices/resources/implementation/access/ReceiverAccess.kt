package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver

/** A [receiver] that the access rules of a resource name, and the [mode] that it has there. */
@InternalSolidApi
public data class ReceiverAccess(
    public val receiver: ShareReceiver,
    public val mode: ShareMode,
)

@InternalSolidApi
public fun List<ReceiverAccess>.strongestByReceiver(): List<ReceiverAccess> =
    groupBy { it.receiver.toRdfSubject() }.values.map { rows ->
        val first = rows.first()
        first.copy(mode = ShareMode.strongest(rows.map { it.mode }) ?: first.mode)
    }
