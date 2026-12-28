package com.erfangholami.androidsolidservices.api.sharing.implementation

/** Returns the SHA-1 digest of [bytes]. It gives a stable name to a node, and it protects nothing. */
internal expect fun sha1(bytes: ByteArray): ByteArray
