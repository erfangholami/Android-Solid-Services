package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.cinterop.ExperimentalForeignApi

@OptIn(ExperimentalForeignApi::class)
internal actual fun softwareKey(algorithm: JwsAlgorithm): ProofKey = SecKeyProofKey.create(algorithm)
