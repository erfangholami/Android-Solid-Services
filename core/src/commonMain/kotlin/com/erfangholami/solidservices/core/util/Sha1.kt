package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.InternalSolidApi

/** Returns the SHA-1 digest of [bytes]. It gives a stable name to a node, and it protects nothing. */
@InternalSolidApi
public expect fun sha1(bytes: ByteArray): ByteArray
