package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.InternalSolidApi
import java.security.MessageDigest

@InternalSolidApi
public actual fun sha1(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(bytes)
