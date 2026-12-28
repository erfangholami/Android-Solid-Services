package com.erfangholami.solidservices.sharing.model.rdf

import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.vocab.DC
import com.erfangholami.solidservices.core.vocab.FOAF
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.sharing.model.CatalogEntry
import com.erfangholami.solidservices.sharing.model.ShareVocabulary
import com.erfangholami.solidservices.sharing.model.SolidShareVocabulary

/**
 * RDF wrapper for `{podRoot}/solidshare/catalog.ttl`, the owner-published
 * list of resources they may consider sharing on request.
 *
 * Each entry is a small named description:
 *
 * ```turtle
 * <{resourceUri}>
 *     rdf:type           solidshare:CatalogEntry ;
 *     dcterms:title      "Trip photos" ;
 *     dcterms:description "Photos from Crete, summer 2026." ;
 *     foaf:depiction     <https://alice.pod/avatars/trip.jpg> .
 * ```
 *
 * The catalog itself is publicly readable; the listed resources remain
 * private until granted.
 *
 * The reflective constructor required by the Solid resource parser is
 * provided.
 */
public class CatalogRDF : SolidRDFResource {

    public constructor(
        identifier: String,
        contentType: String? = null,
        quads: List<RdfQuad>? = null,
        headers: SolidHeaders? = null,
    ) : super(identifier, contentType ?: "application/ld+json", quads, headers)

    /** Returns every entry recorded in the catalog. */
    public fun getEntries(vocab: ShareVocabulary = SolidShareVocabulary): List<CatalogEntry> {
        val entrySubjects = getAllQuads()
            .filter { it.predicate == RDF.TYPE && it.`object` == vocab.catalogEntryType }
            .map { it.subject }
            .distinct()
        return entrySubjects.map { subject ->
            CatalogEntry(
                resourceUri = subject,
                title = forSubject(subject, DC.TITLE) ?: "",
                description = forSubject(subject, DC.DESCRIPTION),
                depictionUri = forSubject(subject, FOAF.DEPICTION),
            )
        }
    }

    /** Writes the triples for [entry] into the catalog document. */
    public fun addEntry(entry: CatalogEntry, vocab: ShareVocabulary = SolidShareVocabulary) {
        addQuad(entry.resourceUri, RDF.TYPE, vocab.catalogEntryType)
        addQuadLiteral(entry.resourceUri, DC.TITLE, entry.title)
        entry.description?.let { addQuadLiteral(entry.resourceUri, DC.DESCRIPTION, it) }
        entry.depictionUri?.let { addQuad(entry.resourceUri, FOAF.DEPICTION, it) }
    }

    /** Removes the entry for [resourceUri]. Returns `true` when the catalog had this entry. */
    public fun removeEntry(resourceUri: String): Boolean = quads.removeAll { it.subject == resourceUri }

    private fun forSubject(subject: String, predicate: String): String? =
        getAllQuads().firstOrNull { it.subject == subject && it.predicate == predicate }?.`object`
}
