package com.erfangholami.androidsolidservices.api.auth.implementation

/** Makes a real pair of keys that lives only in the memory of the test. */
internal expect fun softwareKey(algorithm: JwsAlgorithm): ProofKey

/** Keys in the memory of the test. With [type], each key has this type, and not the type that a provider wants. */
internal class FakeKeyStore(private val type: JwsAlgorithm? = null) : ProofKeyStore {

    val keys: MutableMap<String?, ProofKey> = mutableMapOf()

    override fun key(keyId: String?, algorithm: JwsAlgorithm): ProofKey = keys.getOrPut(keyId) { softwareKey(type ?: algorithm) }

    override fun delete(keyId: String) {
        keys -= keyId
    }
}
