package com.erfangholami.androidsolidservices.api.auth.implementation

/** The place of the keys that sign the DPoP proofs: the Android Keystore, or the Keychain of iOS. */
internal interface ProofKeyStore {

    /**
     * Returns the key of a session, and makes it when there is none.
     *
     * The tokens of the session belong to its key. Thus the store never replaces a key that it cannot read:
     * it throws.
     *
     * @param keyId the id of the key, or `null` for the one key that all sessions of an old version share.
     */
    fun key(keyId: String?, algorithm: JwsAlgorithm): ProofKey

    /** Deletes the keys of a session. */
    fun delete(keyId: String)
}

/** A pair of keys. The private key does not leave the store. */
internal interface ProofKey {

    val algorithm: JwsAlgorithm

    val publicKey: PublicJwk

    /** Returns the signature of [content]. For an `ES` algorithm it has the form that [Der] writes. */
    fun sign(content: ByteArray): ByteArray
}
