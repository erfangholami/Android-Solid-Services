package com.erfangholami.androidsolidservices.api.auth.implementation

import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

internal actual fun softwareKey(algorithm: JwsAlgorithm): ProofKey {
    val curve = algorithm.curve
    val generator = if (curve != null) {
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curve.platformName)) }
    } else {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
    }
    return KeystoreProofKey(algorithm, generator.generateKeyPair())
}
