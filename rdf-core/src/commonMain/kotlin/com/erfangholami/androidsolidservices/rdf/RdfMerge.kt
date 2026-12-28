package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

private const val BLANK = "_:"

/**
 * Returns the statements of this document and of [other] together, each one only once.
 *
 * The label of a blank node has a meaning only in its own document. Thus a blank node of [other] gets
 * a new label when this document uses the same one.
 */
public fun List<RdfQuad>.mergedWith(other: List<RdfQuad>): List<RdfQuad> {
    val own = blankNodes()
    val all = own + other.blankNodes()
    var next = 0
    val labels = other.blankNodes().associateWith { label ->
        if (label !in own) return@associateWith label
        while ("${BLANK}m$next" in all) next++
        "${BLANK}m${next++}"
    }
    return (this + other.map { it.relabelled(labels) }).distinct()
}

private fun List<RdfQuad>.blankNodes(): Set<String> = flatMapTo(LinkedHashSet()) { quad ->
    listOfNotNull(quad.subject, quad.`object`.takeUnless { quad.isLiteralObject }, quad.graph).filter { it.startsWith(BLANK) }
}

private fun RdfQuad.relabelled(labels: Map<String, String>): RdfQuad = copy(
    subject = labels[subject] ?: subject,
    `object` = if (isLiteralObject) `object` else labels[`object`] ?: `object`,
    graph = labels[graph] ?: graph,
)
