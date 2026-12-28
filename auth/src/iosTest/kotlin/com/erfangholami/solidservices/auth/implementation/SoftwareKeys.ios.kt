package com.erfangholami.solidservices.auth.implementation

import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class)
internal actual fun softwareKey(algorithm: JwsAlgorithm): ProofKey = SecKeyProofKey.create(algorithm)
