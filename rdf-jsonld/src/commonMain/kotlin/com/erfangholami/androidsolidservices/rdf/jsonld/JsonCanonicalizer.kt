package com.erfangholami.androidsolidservices.rdf.jsonld

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal object JsonCanonicalizer {

    private const val HEX_RADIX = 16
    private const val HEX_LENGTH = 4
    private val SHORT_ESCAPES = mapOf(
        '"' to "\\\"", '\\' to "\\\\", '\b' to "\\b", '\t' to "\\t", '\n' to "\\n", '\u000C' to "\\f", '\r' to "\\r",
    )

    fun write(element: JsonElement): String = when (element) {
        is JsonNull -> "null"
        is JsonPrimitive -> when {
            element.isString -> quoted(element.content)
            element.flag != null -> element.content
            else -> Decimal.parse(element.content).toJavaScriptText()
        }

        is JsonArray -> element.joinToString(",", "[", "]") { write(it) }
        is JsonObject -> element.keys.sorted().joinToString(",", "{", "}") { "${quoted(it)}:${write(element.getValue(it))}" }
    }

    private fun quoted(text: String): String = buildString {
        append('"')
        text.forEach { char ->
            val escape = SHORT_ESCAPES[char]
            when {
                escape != null -> append(escape)
                char < ' ' -> append("\\u").append(char.code.toString(HEX_RADIX).padStart(HEX_LENGTH, '0'))
                else -> append(char)
            }
        }
        append('"')
    }
}
