package com.erfangholami.androidsolidservices.shared.util

import com.erfangholami.androidsolidservices.shared.InternalSolidApi

private const val RDF_PARSING_LOG_TAG = "RdfParsing"

/** The log of the platform: logcat on Android and the system log on iOS. */
@InternalSolidApi
public expect object PlatformLog {

    /** Writes a line for a developer who examines one problem. */
    public fun debug(tag: String, message: String)

    /** Writes a line about a usual event. */
    public fun info(tag: String, message: String)

    /** Writes a line about a problem that the library handles, with the stack trace of [cause]. */
    public fun warning(tag: String, message: String, cause: Throwable? = null)

    /** Writes a line about a failure, with the stack trace of [cause]. */
    public fun error(tag: String, message: String, cause: Throwable? = null)
}

/** Returns [raw] when it is an IRI. In other cases it writes a warning, which names the caller [where]. */
internal fun validIriOrNull(raw: String, where: String): String? {
    if (IriSyntax.isValid(raw)) return raw
    PlatformLog.warning(RDF_PARSING_LOG_TAG, "$where: malformed URI '$raw'")
    return null
}
