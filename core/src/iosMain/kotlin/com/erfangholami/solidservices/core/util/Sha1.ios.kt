package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.InternalSolidApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA1_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
@InternalSolidApi
public actual fun sha1(bytes: ByteArray): ByteArray {
    val digest = UByteArray(CC_SHA1_DIGEST_LENGTH)
    val input = if (bytes.isEmpty()) ByteArray(1) else bytes
    input.usePinned { source ->
        digest.usePinned { target -> CC_SHA1(source.addressOf(0), bytes.size.convert(), target.addressOf(0)) }
    }
    return digest.toByteArray()
}
