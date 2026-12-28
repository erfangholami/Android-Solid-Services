package com.erfangholami.androidsolidservices.shared.util

import com.erfangholami.androidsolidservices.shared.io.InputStream
import com.erfangholami.androidsolidservices.shared.io.readBytes

/** Reads this [InputStream] to a UTF-8 string and closes it. */
public fun InputStream.toPlainString(): String = use { it.readBytes().decodeToString() }
