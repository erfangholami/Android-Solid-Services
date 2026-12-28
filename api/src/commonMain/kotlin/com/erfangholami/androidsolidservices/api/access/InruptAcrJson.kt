package com.erfangholami.androidsolidservices.api.access

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import com.erfangholami.androidsolidservices.shared.util.IriUtils
import com.erfangholami.androidsolidservices.shared.vocab.ACP
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal object InruptAcrJson {

    private const val INRUPT_CONTEXT_MARKER = "authorization.inrupt.com"

    fun parseOrNull(text: String, base: String): List<RdfQuad>? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        return if (hasInruptContext(root["@context"])) AcrReader(base).read(root) else null
    }

    private fun hasInruptContext(context: JsonElement?): Boolean = when (context) {
        is JsonPrimitive, is JsonArray -> INRUPT_CONTEXT_MARKER in context.toString()
        else -> false
    }
}

private class AcrReader(private val base: String) {

    private val quads = mutableListOf<RdfQuad>()

    fun read(root: JsonObject): List<RdfQuad> {
        val acr = root.iri("id") ?: base
        add(acr, RDF.TYPE, ACP.ACCESS_CONTROL_RESOURCE)
        root.iri("resource")?.let { add(acr, ACP.RESOURCE, it) }
        root.objects("accessControl").forEach { addAccessControl(it, acr, ACP.ACCESS_CONTROL) }
        root.objects("memberAccessControl").forEach { addAccessControl(it, acr, ACP.MEMBER_ACCESS_CONTROL) }
        return quads
    }

    private fun addAccessControl(accessControl: JsonObject, acr: String, link: String) {
        val id = accessControl.iri("id") ?: return
        add(acr, link, id)
        add(id, RDF.TYPE, ACP.ACCESS_CONTROL_TYPE)
        accessControl.objects("apply").forEach { addPolicy(it, id) }
    }

    private fun addPolicy(policy: JsonObject, accessControl: String) {
        val id = policy.iri("id") ?: return
        add(accessControl, ACP.APPLY, id)
        add(id, RDF.TYPE, ACP.POLICY)
        policy.iris("allow").forEach { add(id, ACP.ALLOW, it) }
        policy.iris("deny").forEach { add(id, ACP.DENY, it) }
        policy.objects("allOf").forEach { addMatcher(it, id, ACP.ALL_OF) }
        policy.objects("anyOf").forEach { addMatcher(it, id, ACP.ANY_OF) }
        policy.objects("noneOf").forEach { addMatcher(it, id, ACP.NONE_OF) }
    }

    private fun addMatcher(matcher: JsonObject, policy: String, link: String) {
        val id = matcher.iri("id") ?: return
        add(policy, link, id)
        add(id, RDF.TYPE, ACP.MATCHER)
        matcher.iris("agent").forEach { add(id, ACP.AGENT, it) }
        matcher.iris("client").forEach { add(id, ACP.CLIENT, it) }
        matcher.iris("issuer").forEach { add(id, ACP.ISSUER, it) }
        matcher.iris("vc").forEach { add(id, ACP.VC, it) }
    }

    private fun add(subject: String, predicate: String, value: String) {
        quads += RdfQuad(subject = subject, predicate = predicate, `object` = value)
    }

    private fun JsonObject.iri(key: String): String? = get(key).toIri()

    private fun JsonObject.iris(key: String): List<String> = array(key).mapNotNull { it.toIri() }

    private fun JsonObject.objects(key: String): List<JsonObject> = array(key).filterIsInstance<JsonObject>()

    private fun JsonObject.array(key: String): List<JsonElement> = get(key) as? JsonArray ?: emptyList()

    private fun JsonElement?.toIri(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.let { IriUtils.resolve(base, it.content) }
}
