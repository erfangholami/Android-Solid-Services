package com.erfangholami.androidsolidservices.rdf.jsonld

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal class Expander(private val contexts: ContextProcessor, private val iris: IriCheck) {

    fun expand(document: JsonElement, base: String?): List<JsonElement> {
        val expanded = expand(ActiveContext(base), null, document, base)
        val graph = (expanded as? JsonObject)?.takeIf { it.size == 1 }?.get(GRAPH)
        return (graph ?: expanded).items()
    }

    private fun expand(
        context: ActiveContext,
        property: String?,
        element: JsonElement,
        baseUrl: String?,
        fromMap: Boolean = false,
    ): JsonElement? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> scalar(context, property, element)
        is JsonArray -> array(context, property, element, baseUrl, fromMap)
        is JsonObject -> NodeExpansion(property, element, baseUrl, contextOf(context, property, element, baseUrl, fromMap)).expand()
    }

    private fun scalar(context: ActiveContext, property: String?, value: JsonPrimitive): JsonElement? {
        if (property == null || property == GRAPH) return null
        return value(scoped(context, context.scope(property)), property, value)
    }

    private fun array(context: ActiveContext, property: String?, items: JsonArray, baseUrl: String?, fromMap: Boolean): JsonArray {
        val nestedLists = LIST in containerOf(context, property)
        val result = ArrayList<JsonElement>(items.size)
        items.forEach { item ->
            val expanded = expand(context, property, item, baseUrl, fromMap)
            if (expanded is JsonArray && nestedLists) result.add(jsonObjectOf(LIST to expanded)) else result.addAll(expanded.items())
        }
        return JsonArray(result)
    }

    private fun value(context: ActiveContext, property: String, value: JsonPrimitive): JsonObject {
        val type = context.terms[property]?.type
        if (value.isString && (type == ID || type == VOCAB)) {
            return jsonObjectOf(ID to JsonPrimitive(context.expand(value.content, documentRelative = true, vocab = type == VOCAB)))
        }
        val result = linkedMapOf<String, JsonElement>(VALUE to value)
        if (type != null && type !in NOT_DATATYPES) {
            result[TYPE] = JsonPrimitive(type)
        } else if (value.isString) {
            context.languageOf(property)?.let { result[LANGUAGE] = JsonPrimitive(it) }
            context.directionOf(property)?.let { result[DIRECTION] = JsonPrimitive(it) }
        }
        return JsonObject(result)
    }

    private fun contextOf(
        context: ActiveContext,
        property: String?,
        element: JsonObject,
        baseUrl: String?,
        fromMap: Boolean,
    ): ActiveContext {
        val previous = context.previous?.takeUnless {
            fromMap ||
                element.keys.any { key -> context.expand(key) == VALUE } ||
                (element.size == 1 && context.expand(element.keys.first()) == ID)
        }
        val scoped = scoped(previous ?: context, context.scope(property))
        return element[CONTEXT]?.let { contexts.process(scoped, it, baseUrl) } ?: scoped
    }

    private fun scoped(context: ActiveContext, definition: TermDefinition?): ActiveContext =
        definition?.context?.let { contexts.process(context, it, definition.baseUrl, overrideProtected = true) } ?: context

    private fun containerOf(context: ActiveContext, property: String?): Set<String> =
        property?.let(context.terms::get)?.container.orEmpty()

    private inner class NodeExpansion(
        private val property: String?,
        private val element: JsonObject,
        private val baseUrl: String?,
        private val typeScoped: ActiveContext,
    ) {
        private val keywords = LinkedHashMap<String, JsonElement>()
        private val properties = LinkedHashMap<String, MutableList<JsonElement>>()
        private val reversed = LinkedHashMap<String, MutableList<JsonElement>>()
        private var isJson = false

        fun expand(): JsonElement? {
            addEntries(typedContext(), element)
            return result()
        }

        private fun typedContext(): ActiveContext {
            val types = element.entries.filter { typeScoped.expand(it.key) == TYPE }.sortedBy { it.key }.map { it.value.items() }
            var active = typeScoped
            types.forEach { values ->
                values.mapNotNull { it.text }.sorted().forEach { type ->
                    typeScoped.scope(type)?.let { active = contexts.process(active, it.context!!, it.baseUrl, propagate = false) }
                }
            }
            isJson = types.firstOrNull()?.lastOrNull()?.text?.let { active.expand(it) } == JSON
            return active
        }

        private fun addEntries(active: ActiveContext, source: JsonObject) {
            val nests = ArrayList<String>()
            for (entry in source) addEntry(active, entry.key, entry.value, nests)
            if (nests.isNotEmpty()) addNested(active, source, nests)
        }

        private fun addEntry(active: ActiveContext, key: String, value: JsonElement, nests: MutableList<String>) {
            val name = if (key == CONTEXT) null else active.expand(key)
            when {
                name == null -> Unit
                isKeyword(name) -> {
                    if (property == REVERSE) fail(JsonLdError.INVALID_REVERSE_PROPERTY_MAP, key)
                    if (name == NEST) nests.add(key) else addKeyword(active, name, value)
                }

                ':' in name -> {
                    val expanded = expandProperty(active, key, active.terms[key], value)
                    if (expanded != null) addProperty(active.terms[key], name, expanded)
                }
            }
        }

        private fun addNested(active: ActiveContext, source: JsonObject, nests: List<String>) {
            nests.forEach { key ->
                val scoped = scoped(active, active.scope(key))
                source.getValue(key).items().forEach { nested ->
                    if (nested !is JsonObject || nested.keys.any { scoped.expand(it) == VALUE }) fail(JsonLdError.INVALID_NEST_VALUE, key)
                    addEntries(scoped, nested)
                }
            }
        }

        private fun addKeyword(active: ActiveContext, keyword: String, value: JsonElement) {
            if (keyword in keywords && keyword != INCLUDED && keyword != TYPE) fail(JsonLdError.COLLIDING_KEYWORDS, keyword)
            when (keyword) {
                ID -> keywords[ID] = identifier(active, value)
                TYPE -> addTypes(value)
                GRAPH -> keywords[GRAPH] = JsonArray(expand(active, GRAPH, value, baseUrl).items())
                INCLUDED -> addIncluded(active, value)
                VALUE, LANGUAGE, INDEX, DIRECTION -> keywords[keyword] = checked(keyword, value)
                LIST -> if (!isFreeFloating()) keywords[LIST] = JsonArray(expand(active, property, value, baseUrl).items())
                SET -> keywords[SET] = JsonArray(expand(active, property, value, baseUrl).items())
                REVERSE -> addReverse(active, value)
            }
        }

        private fun identifier(active: ActiveContext, value: JsonElement): JsonElement {
            val id = value.text ?: fail(JsonLdError.INVALID_ID_VALUE, value)
            return JsonPrimitive(active.expand(id, documentRelative = true, vocab = false))
        }

        private fun checked(keyword: String, value: JsonElement): JsonElement {
            val (isLegal, error) = when (keyword) {
                VALUE -> (isJson || value is JsonPrimitive) to JsonLdError.INVALID_VALUE_OBJECT_VALUE
                LANGUAGE -> (value.text != null) to JsonLdError.INVALID_LANGUAGE_TAGGED_STRING
                INDEX -> (value.text != null) to JsonLdError.INVALID_INDEX_VALUE
                else -> (ContextProcessor.direction(value) != null) to JsonLdError.INVALID_BASE_DIRECTION
            }
            return if (isLegal) value else fail(error, value)
        }

        private fun addTypes(value: JsonElement) {
            val types = value.items().map { item ->
                JsonPrimitive(typeScoped.expand(item.text ?: fail(JsonLdError.INVALID_TYPE_VALUE, value), documentRelative = true))
            }
            val existing = keywords[TYPE]
            keywords[TYPE] = if (existing == null && value !is JsonArray) types.single() else JsonArray(existing.items() + types)
        }

        private fun addIncluded(active: ActiveContext, value: JsonElement) {
            val nodes = expand(active, null, value, baseUrl).items()
            if ((nodes.isEmpty() && value.items().isNotEmpty()) || !nodes.all(::isNode)) fail(JsonLdError.INVALID_INCLUDED_VALUE, value)
            keywords[INCLUDED] = JsonArray(keywords[INCLUDED].items() + nodes)
        }

        private fun addReverse(active: ActiveContext, value: JsonElement) {
            if (value !is JsonObject) fail(JsonLdError.INVALID_REVERSE_VALUE, value)
            val expanded = expand(active, REVERSE, value, baseUrl) as? JsonObject ?: return
            expanded.forEach { (name, items) ->
                if (name == REVERSE) {
                    (items as JsonObject).forEach { (twice, values) -> properties.getOrPut(twice, ::ArrayList).addAll(values.items()) }
                } else {
                    addReversed(name, items)
                }
            }
        }

        private fun addReversed(name: String, items: JsonElement) {
            items.items().forEach { item ->
                if (!isNode(item)) fail(JsonLdError.INVALID_REVERSE_PROPERTY_VALUE, item)
                reversed.getOrPut(name, ::ArrayList).add(item)
            }
        }

        private fun expandProperty(active: ActiveContext, key: String, definition: TermDefinition?, value: JsonElement): JsonElement? {
            val container = definition?.container.orEmpty()
            return when {
                definition?.type == JSON -> jsonObjectOf(VALUE to value, TYPE to JsonPrimitive(JSON))
                value is JsonObject && LANGUAGE in container -> languageMap(active, key, value)
                value is JsonObject && (INDEX in container || TYPE in container || ID in container) -> indexMap(active, key, value)
                else -> expand(active, key, value, baseUrl)
            }
        }

        private fun addProperty(definition: TermDefinition?, name: String, expanded: JsonElement) {
            val container = definition?.container.orEmpty()
            val isList = expanded is JsonObject && LIST in expanded
            var items = if (LIST in container && !isList) listOf(jsonObjectOf(LIST to JsonArray(expanded.items()))) else expanded.items()
            if (GRAPH in container && ID !in container && INDEX !in container) {
                items = items.map { jsonObjectOf(GRAPH to JsonArray(it.items())) }
            }
            if (definition?.reverse == true) addReversed(name, JsonArray(items)) else properties.getOrPut(name, ::ArrayList).addAll(items)
        }

        private fun languageMap(active: ActiveContext, key: String, map: JsonObject): JsonElement {
            val direction = active.directionOf(key)
            val result = ArrayList<JsonElement>()
            map.forEach { (language, texts) ->
                texts.items().filter { it !is JsonNull }.forEach { text ->
                    if (text.text == null) fail(JsonLdError.INVALID_LANGUAGE_MAP_VALUE, text)
                    val entries = linkedMapOf(VALUE to text)
                    if (active.expand(language) != NONE) entries[LANGUAGE] = JsonPrimitive(language)
                    if (direction != null) entries[DIRECTION] = JsonPrimitive(direction)
                    result.add(JsonObject(entries))
                }
            }
            return JsonArray(result)
        }

        private fun indexMap(active: ActiveContext, key: String, map: JsonObject): JsonElement {
            val definition = active.terms.getValue(key)
            val result = ArrayList<JsonElement>()
            map.forEach { (index, value) ->
                val context = if (TYPE in definition.container) typeMapContext(active, index) else active
                val name = active.expand(index)
                expand(context, key, JsonArray(value.items()), baseUrl, fromMap = true).items().forEach { item ->
                    val entries = LinkedHashMap(if (GRAPH in definition.container && !isGraph(item)) graphOf(item) else item as JsonObject)
                    if (name != NONE) addIndex(active, definition, entries, index, name)
                    result.add(JsonObject(entries))
                }
            }
            return JsonArray(result)
        }

        private fun typeMapContext(active: ActiveContext, type: String): ActiveContext {
            val context = active.previous ?: active
            val scope = context.scope(type) ?: return active
            return contexts.process(context, scope.context!!, scope.baseUrl)
        }

        private fun addIndex(
            active: ActiveContext,
            definition: TermDefinition,
            entries: MutableMap<String, JsonElement>,
            index: String,
            name: String?,
        ) {
            val container = definition.container
            when {
                INDEX in container && definition.index != null && definition.index != INDEX -> {
                    val target = active.expand(definition.index)!!
                    if (VALUE in entries) fail(JsonLdError.INVALID_VALUE_OBJECT, "a value is in an index map")
                    entries[target] = JsonArray(listOf(value(active, definition.index, JsonPrimitive(index))) + entries[target].items())
                }

                INDEX in container -> if (INDEX !in entries) entries[INDEX] = JsonPrimitive(index)
                ID in container -> if (ID !in entries) {
                    entries[ID] = JsonPrimitive(active.expand(index, documentRelative = true, vocab = false))
                }

                TYPE in container -> entries[TYPE] = JsonArray(listOf(JsonPrimitive(name)) + entries[TYPE].items())
            }
        }

        private fun result(): JsonElement? {
            if (VALUE in keywords) return valueObject()
            if (SET in keywords || LIST in keywords) {
                val others = keywords.keys + properties.keys + (if (reversed.isEmpty()) emptySet() else setOf(REVERSE)) - SET - LIST - INDEX
                if (others.isNotEmpty() || (SET in keywords && LIST in keywords)) fail(JsonLdError.INVALID_SET_OR_LIST_OBJECT, "it has the entries $others")
                keywords[SET]?.let { return it }
            }
            keywords[TYPE]?.let { keywords[TYPE] = JsonArray(it.items()) }
            val result = LinkedHashMap<String, JsonElement>(keywords)
            properties.forEach { (name, values) -> result[name] = JsonArray(values) }
            if (reversed.isNotEmpty()) result[REVERSE] = JsonObject(reversed.mapValues { JsonArray(it.value) })
            val only = result.keys.singleOrNull()
            val saysNothing = result.isEmpty() || LIST in result || only == ID
            return if (only == LANGUAGE || (isFreeFloating() && saysNothing)) null else JsonObject(result)
        }

        private fun isFreeFloating(): Boolean = property == null || property == GRAPH

        private fun valueObject(): JsonElement? {
            val value = keywords.getValue(VALUE)
            val type = keywords[TYPE]
            val language = keywords[LANGUAGE]
            val isPlain = properties.isEmpty() && reversed.isEmpty() && keywords.keys.all { it in VALUE_ENTRIES }
            val hasTwoTypes = type != null && (language != null || DIRECTION in keywords)
            if (!isPlain || hasTwoTypes) fail(JsonLdError.INVALID_VALUE_OBJECT, element)
            if (type?.text != JSON) {
                if (value is JsonNull) return null
                if (language != null && value.text == null) fail(JsonLdError.INVALID_LANGUAGE_TAGGED_VALUE, element)
                if (type != null && type.text?.let(iris::isWellFormed) != true) fail(JsonLdError.INVALID_TYPED_VALUE, element)
            }
            return if (isFreeFloating()) null else JsonObject(keywords)
        }
    }

    private companion object {
        val NOT_DATATYPES = setOf(ID, NONE, VOCAB)
        val VALUE_ENTRIES = setOf(DIRECTION, INDEX, LANGUAGE, TYPE, VALUE)

        fun isGraph(element: JsonElement): Boolean =
            element is JsonObject && GRAPH in element && element.keys.all { it == GRAPH || it == ID || it == INDEX }

        fun graphOf(element: JsonElement): JsonObject = jsonObjectOf(GRAPH to JsonArray(element.items()))
    }
}
