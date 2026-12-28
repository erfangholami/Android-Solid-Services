package com.erfangholami.androidsolidservices.api.auth.implementation

/** Returns the SHA-256 hash of [bytes]. */
internal expect fun sha256(bytes: ByteArray): ByteArray

/** Returns [size] bytes that nobody can predict. */
internal expect fun secureRandomBytes(size: Int): ByteArray

/**
 * Says whether the owner of [key] made [signature] for [content].
 *
 * The signature of an `ES` algorithm has the form that [Der] writes. The caller makes sure that [key] is a
 * key for [algorithm].
 */
internal expect fun isSignatureOf(
    key: PublicJwk,
    algorithm: JwsAlgorithm,
    content: ByteArray,
    signature: ByteArray,
): Boolean
