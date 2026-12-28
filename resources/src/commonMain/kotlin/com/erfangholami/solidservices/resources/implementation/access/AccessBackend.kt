package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver

@InternalSolidApi
public interface AccessBackend {

    public suspend fun grant(
        webId: String,
        resourceUri: String,
        mode: ShareMode,
        receiver: ShareReceiver,
        isContainer: Boolean,
        includeImpliedModes: Boolean = true,
    )

    public suspend fun revoke(
        webId: String,
        resourceUri: String,
        receiver: ShareReceiver,
        isContainer: Boolean,
    )

    /** Returns each receiver except the owner one time, with its strongest mode. */
    public suspend fun listAccess(
        webId: String,
        resourceUri: String,
    ): List<ReceiverAccess>

    public suspend fun ensureOwnerOnly(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    )

    public suspend fun reclaimOwnerControl(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    )
}
