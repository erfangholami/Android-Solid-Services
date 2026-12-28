package com.erfangholami.androidsolidservices.shared.model.resource

import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.parcel.CodecParcelable
import com.erfangholami.androidsolidservices.shared.parcel.ParcelCreator
import com.erfangholami.androidsolidservices.shared.parcel.parcelCreator
import kotlin.jvm.JvmField

/**
 * The outcome of a `probeAccess` call: what access the current user effectively holds on a
 * resource, read from its `WAC-Allow` response header.
 *
 * Note the third state — "couldn't determine" — is *not* modelled here: it is a
 * [com.erfangholami.androidsolidservices.shared.result.SolidResult.Failure] on the probe (a
 * 401 blip, 5xx, or transport error), so a caller must not mistake it for [Denied]. Only
 * [Accessible] and [Denied] are authoritative answers.
 *
 * Lives in `shared` (and is a [CodecParcelable]) because the probe is offered by both the
 * in-process API and the IPC surface, and both must speak the same type. The one [CREATOR] on this
 * parent makes both variants.
 */
public sealed interface AccessProbe : CodecParcelable {

    /**
     * The resource is reachable and the user holds [modes] (a subset of
     * View/Add/Edit — i.e. Read/Append/Write). [ownerWebId] is the resource's
     * `solid:owner`, or `null` when the server does not advertise one.
     */
    public data class Accessible(
        val modes: Set<ShareMode>,
        val ownerWebId: String?,
    ) : AccessProbe

    /** The resource exists but access is denied (403), or it does not exist (404). */
    public data object Denied : AccessProbe

    public companion object {

        @JvmField
        public val CREATOR: ParcelCreator<AccessProbe> = parcelCreator()
    }
}
