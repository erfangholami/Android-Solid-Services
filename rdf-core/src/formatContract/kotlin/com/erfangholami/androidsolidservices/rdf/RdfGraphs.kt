package com.erfangholami.androidsolidservices.rdf

import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad

/** Compares sets of statements without regard to the labels of their blank nodes. */
internal object RdfGraphs {

    fun isomorphic(first: Collection<RdfQuad>, second: Collection<RdfQuad>): Boolean {
        val left = first.toSet()
        val right = second.toSet()
        return left.size == right.size && match(left, right, emptyMap(), emptyMap())
    }

    fun describe(quads: Collection<RdfQuad>): String =
        quads.toSet().map { it.toString() }.sorted().joinToString("\n")

    private fun match(left: Set<RdfQuad>, right: Set<RdfQuad>, leftFixed: Map<String, Int>, rightFixed: Map<String, Int>): Boolean {
        val leftColours = colours(left, leftFixed)
        val rightColours = colours(right, rightFixed)
        val leftClasses = leftColours.entries.groupBy({ it.value }, { it.key })
        val rightClasses = rightColours.entries.groupBy({ it.value }, { it.key })
        if (leftClasses.mapValues { it.value.size } != rightClasses.mapValues { it.value.size }) return false
        val open = leftClasses.values.filter { it.size > 1 }.minByOrNull { it.size }
            ?: return left.map { it.coloured(leftColours) }.toSet() == right.map { it.coloured(rightColours) }.toSet()
        val mark = leftFixed.size + 1
        val chosen = open.first()
        return rightClasses.getValue(leftColours.getValue(chosen)).any { candidate ->
            match(left, right, leftFixed + (chosen to mark), rightFixed + (candidate to mark))
        }
    }

    private fun colours(quads: Set<RdfQuad>, fixed: Map<String, Int>): Map<String, Int> {
        val around = HashMap<String, MutableList<RdfQuad>>()
        quads.forEach { quad -> quad.blankNodes().forEach { around.getOrPut(it, ::ArrayList).add(quad) } }
        var colours = around.keys.associateWith { fixed[it] ?: 0 }
        while (true) {
            val next = around.mapValues { (node, statements) ->
                31 * (fixed[node] ?: 0) + statements.map { it.coloured(colours, node) }.sorted().hashCode()
            }
            if (next.values.toSet().size <= colours.values.toSet().size) return next
            colours = next
        }
    }

    private fun RdfQuad.blankNodes(): Set<String> =
        listOfNotNull(subject, predicate, `object`.takeUnless { isLiteralObject }, graph).filter { it.startsWith("_:") }.toSet()

    private fun RdfQuad.coloured(colours: Map<String, Int>, self: String? = null): String {
        fun name(term: String?): String = when {
            term == null || !term.startsWith("_:") -> term.orEmpty()
            term == self -> "_:self"
            else -> "_:${colours[term]}"
        }
        val value = if (isLiteralObject) "\"${`object`}\"^^$datatype@$language" else name(`object`)
        return listOf(name(subject), name(predicate), value, name(graph)).joinToString(" ")
    }
}
