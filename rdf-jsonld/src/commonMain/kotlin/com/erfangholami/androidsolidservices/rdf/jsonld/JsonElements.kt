package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfSyntaxException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val MAX_DEPTH = 64
private val OFFSET = Regex("offset (\\d+)")
private val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

internal val JsonElement.text: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal val JsonElement.flag: Boolean?
    get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()

internal fun JsonElement?.items(): List<JsonElement> = when (this) {
    null -> emptyList()
    is JsonArray -> this
    else -> listOf(this)
}

internal fun jsonObjectOf(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*entries))

internal fun isNode(element: JsonElement): Boolean =
    element is JsonObject && VALUE !in element && LIST !in element && SET !in element

@Suppress("SwallowedException")
internal fun parseJson(text: String): JsonElement {
    checkDepth(text)
    val element = try {
        Json.parseToJsonElement(text.removePrefix("\uFEFF"))
    } catch (e: SerializationException) {
        throw notJson(text, OFFSET.find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull())
    }
    checkLiterals(element)
    return element
}

private fun notJson(text: String, offset: Int?): RdfSyntaxException {
    val before = offset?.let(text::take)
    return RdfSyntaxException(
        "The document is not correct JSON",
        line = before?.count { it == '\n' }?.plus(1),
        column = before?.let { it.length - it.lastIndexOf('\n') },
    )
}

private fun checkDepth(text: String) {
    var depth = 0
    var inString = false
    var index = 0
    while (index < text.length) {
        when (text[index]) {
            '"' -> inString = !inString
            '\\' -> if (inString) index++
            '{', '[' -> if (!inString && ++depth > MAX_DEPTH) throw RdfSyntaxException("The document has more than $MAX_DEPTH levels")
            '}', ']' -> if (!inString) depth--
        }
        index++
    }
}

private fun checkLiterals(element: JsonElement) {
    when (element) {
        is JsonNull -> Unit
        is JsonPrimitive -> if (!element.isString && element.flag == null && !NUMBER.matches(element.content)) {
            throw RdfSyntaxException("The document is not correct JSON: a text has no quotes")
        }

        is JsonArray -> element.forEach(::checkLiterals)
        is JsonObject -> element.values.forEach(::checkLiterals)
    }
}
