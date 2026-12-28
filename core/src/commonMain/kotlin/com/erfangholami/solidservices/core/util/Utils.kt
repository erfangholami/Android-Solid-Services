package com.erfangholami.solidservices.core.util

import com.erfangholami.solidservices.core.io.InputStream
import com.erfangholami.solidservices.core.io.readBytes

/** Reads this [InputStream] to a UTF-8 string and closes it. */
public fun InputStream.toPlainString(): String = use { it.readBytes().decodeToString() }
