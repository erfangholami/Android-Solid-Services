package com.erfangholami.androidsolidservices.shared.util

import com.erfangholami.androidsolidservices.shared.InternalSolidApi
import platform.Foundation.NSLog

@InternalSolidApi
public actual object PlatformLog {

    public actual fun debug(tag: String, message: String): Unit = write("D", tag, message, null)

    public actual fun info(tag: String, message: String): Unit = write("I", tag, message, null)

    public actual fun warning(tag: String, message: String, cause: Throwable?): Unit = write("W", tag, message, cause)

    public actual fun error(tag: String, message: String, cause: Throwable?): Unit = write("E", tag, message, cause)

    private fun write(level: String, tag: String, message: String, cause: Throwable?) {
        val trace = cause?.let { "\n" + it.stackTraceToString() }.orEmpty()
        NSLog("$level/$tag: $message$trace".replace("%", "%%"))
    }
}
