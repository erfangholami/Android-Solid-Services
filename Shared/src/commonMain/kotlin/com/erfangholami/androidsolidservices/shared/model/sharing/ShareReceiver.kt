package com.erfangholami.androidsolidservices.shared.model.sharing

import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver.Companion.KIND_GROUP
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver.Companion.KIND_PUBLIC
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver.Companion.KIND_WEBID
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver.Companion.from
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareReceiver.Companion.fromKind
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelable
import com.erfangholami.androidsolidservices.shared.parcel.CommonParcelize
import com.erfangholami.androidsolidservices.shared.vocab.Solid

/**
 * Identifies the recipient of a share.
 *
 * - [WebIdReceiver]  — a single Solid user identified by WebID.
 * - [GroupReceiver]  — a `vcard:Group` whose members are granted access.
 * - [Public]         — any agent (`foaf:Agent`); resource is reachable by URL.
 */
public sealed class ShareReceiver : CommonParcelable {

    /**
     * The RDF subject IRI used to represent this receiver in a share index:
     * the WebID, the group URI, or `foaf:Agent` for [Public]. Reverse with
     * [from].
     */
    public abstract fun toRdfSubject(): String

    @CommonParcelize
    public data class WebIdReceiver(val webId: String) : ShareReceiver() {
        override fun toRdfSubject(): String = webId
    }

    @CommonParcelize
    public data class GroupReceiver(val groupUri: String) : ShareReceiver() {
        override fun toRdfSubject(): String = groupUri
    }

    @CommonParcelize
    public data object Public : ShareReceiver() {
        override fun toRdfSubject(): String = Solid.PUBLIC_AGENT
    }

    /**
     * The discriminator used to flatten this receiver for AIDL transport,
     * one of [KIND_WEBID], [KIND_GROUP], or [KIND_PUBLIC]. Pair with [value]
     * and reconstruct via [fromKind].
     */
    public fun kind(): Int = when (this) {
        is WebIdReceiver -> KIND_WEBID
        is GroupReceiver -> KIND_GROUP
        is Public -> KIND_PUBLIC
    }

    /**
     * The IRI payload that accompanies [kind] over AIDL: the WebID or group
     * URI, or `null` for [Public] (which carries no identifier).
     */
    public fun value(): String? = when (this) {
        is WebIdReceiver -> webId
        is GroupReceiver -> groupUri
        is Public -> null
    }

    public companion object {
        public const val KIND_WEBID: Int = 0
        public const val KIND_GROUP: Int = 1
        public const val KIND_PUBLIC: Int = 2

        /**
         * Reverses [toRdfSubject]. The kind hint distinguishes a WebID from a group URI
         * since both are arbitrary IRIs in RDF.
         */
        public fun from(rdfSubject: String, isGroup: Boolean = false): ShareReceiver = when {
            rdfSubject == Solid.PUBLIC_AGENT -> Public
            isGroup -> GroupReceiver(rdfSubject)
            else -> WebIdReceiver(rdfSubject)
        }

        /** Reconstructs a receiver from its AIDL `(kind, value)` representation. */
        public fun fromKind(kind: Int, value: String?): ShareReceiver = when (kind) {
            KIND_WEBID -> WebIdReceiver(value ?: error("WebID value is required"))
            KIND_GROUP -> GroupReceiver(value ?: error("Group URI is required"))
            KIND_PUBLIC -> Public
            else -> error("Unknown receiver kind: $kind")
        }

        /**
         * The non-throwing [fromKind], returning `null` for a kind this build does not know or a
         * missing identifier.
         *
         * Use this when decoding values that arrived over AIDL. The services are exported and the
         * two sides ship independently, so `(kind, value)` is untrusted input: [fromKind] would
         * raise on a binder thread, where an exception costs the process rather than the call.
         */
        public fun fromKindOrNull(kind: Int, value: String?): ShareReceiver? = when (kind) {
            KIND_WEBID -> value?.let(::WebIdReceiver)
            KIND_GROUP -> value?.let(::GroupReceiver)
            KIND_PUBLIC -> Public
            else -> null
        }
    }
}
