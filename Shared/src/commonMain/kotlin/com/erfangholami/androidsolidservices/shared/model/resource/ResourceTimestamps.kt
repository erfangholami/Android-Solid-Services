package com.erfangholami.androidsolidservices.shared.model.resource

import kotlin.time.Instant

private const val MILLIS_IN_A_SECOND = 1000

private const val DAY = 1
private const val MONTH = 2
private const val YEAR = 3
private const val HOUR_AND_MINUTE = 4
private const val SECOND = 5
private const val OFFSET = 6
private const val OFFSET_HOUR_END = 3

private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

private val HTTP_DATE = Regex(
    """(?:[A-Za-z]{3}, )?(\d{1,2}) ([A-Za-z]{3}) (\d{4}) (\d{2}:\d{2})(?::(\d{2}))? ([Gg][Mm][Tt]|[+-]\d{4})""",
)

private val ISO_WITHOUT_SECONDS = Regex("""(.*[Tt]\d{2}:\d{2})([Zz]|[+-]\d{2}:\d{2})""")

internal fun parseIsoInstantMillis(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val text = ISO_WITHOUT_SECONDS.matchEntire(raw)?.let { "${it.groupValues[1]}:00${it.groupValues[2]}" } ?: raw
    return Instant.parseOrNull(text)?.toEpochMilliseconds()
}

internal fun parseHttpDateMillis(raw: String?): Long? {
    val parts = raw?.let(HTTP_DATE::matchEntire)?.groupValues ?: return null
    val month = MONTHS.indexOf(parts[MONTH].lowercase()) + 1
    val date = "${parts[YEAR]}-${month.twoDigits()}-${parts[DAY].padStart(2, '0')}"
    val zone = parts[OFFSET]
    val offset = if (zone.length == OFFSET_HOUR_END) "Z" else "${zone.take(OFFSET_HOUR_END)}:${zone.drop(OFFSET_HOUR_END)}"
    val time = "${parts[HOUR_AND_MINUTE]}:${parts[SECOND].ifEmpty { "00" }}"
    return Instant.parseOrNull("${date}T$time$offset")?.toEpochMilliseconds()
}

internal fun statSecondsToMillis(seconds: Long?): Long? = seconds?.let { it * MILLIS_IN_A_SECOND }

private fun Int.twoDigits(): String = toString().padStart(2, '0')
