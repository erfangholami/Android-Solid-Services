package com.erfangholami.androidsolidservices.shared.model.grant

import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelable
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize
import kotlinx.serialization.Serializable

/** One target of a grant and the [level] the app holds on it. */
@CommonParcelize
@Serializable
public data class GrantEntry(
    val target: GrantTarget,
    val level: AccessLevel,
) : CommonParcelable
