package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Returns the text of the field [name], or `null` when it is absent or empty. */
internal fun JsonObject.text(name: String): String? = get(name).textOrNull()

/** Returns the texts of the array [name], or `null` when there is no such array. */
internal fun JsonObject.texts(name: String): List<String>? = (get(name) as? JsonArray)?.mapNotNull { it.textOrNull() }

/** Returns the whole number of the field [name], or `null` when it is not a number. */
internal fun JsonObject.number(name: String): Long? =
    (get(name) as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

/** Returns each field that is not in [known], with its value as a text. */
internal fun JsonObject.textsExcept(known: Set<String>): Map<String, String> =
    filterKeys { it !in known }.mapValues { (_, value) -> (value as? JsonPrimitive)?.content ?: value.toString() }

private fun JsonElement?.textOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }
