package com.erfangholami.androidsolidservices.rdf.jsonld

import com.apicatalog.jsonld.JsonLd
import com.apicatalog.jsonld.JsonLdOptions
import com.apicatalog.jsonld.JsonLdVersion
import com.apicatalog.jsonld.document.JsonDocument
import com.apicatalog.jsonld.http.media.MediaType
import com.apicatalog.jsonld.loader.DocumentLoader
import com.apicatalog.jsonld.serialization.QuadsToJsonld
import com.apicatalog.jsonld.uri.UriValidationPolicy
import com.apicatalog.rdf.api.RdfQuadConsumer
import com.erfangholami.androidsolidservices.shared.model.resource.RdfQuad
import jakarta.json.spi.JsonProvider
import java.net.URI

/** The JSON-LD engine of the library up to version 0.8.1, with the options that the library gave it. */
internal class Titanium(private val find: (String) -> String?) {

    private val loader = DocumentLoader { url, _ ->
        JsonDocument.of(MediaType.JSON_LD, requireNotNull(find(url.toString())) { "no document $url" }.byteInputStream())
            .apply { documentUrl = url }
    }

    fun read(document: String, baseIri: String?): List<RdfQuad> {
        val options = JsonLdOptions().apply {
            baseIri?.let { base = URI.create(it) }
            rdfDirection = JsonLdOptions.RdfDirection.I18N_DATATYPE
            processingMode = JsonLdVersion.V1_1
            isProduceGeneralizedRdf = true
            uriValidation = UriValidationPolicy.SchemeOnly
            documentLoader = loader
        }
        val result = ArrayList<RdfQuad>()
        JsonLd.toRdf(JsonDocument.of(document.byteInputStream())).options(options).provide(
            object : RdfQuadConsumer {
                override fun quad(
                    subject: String,
                    predicate: String,
                    `object`: String,
                    datatype: String?,
                    language: String?,
                    direction: String?,
                    graph: String?,
                ): RdfQuadConsumer = apply { result.add(RdfQuad(subject, predicate, `object`, datatype, language, graph)) }
            },
        )
        return result
    }

    fun write(quads: List<RdfQuad>, prefixes: Map<String, String>): String {
        val converter = QuadsToJsonld()
        quads.forEach { converter.quad(it.subject, it.predicate, it.`object`, it.datatype, it.language, null, it.graph) }
        val context = JsonProvider.provider().createObjectBuilder().apply { prefixes.forEach(::add) }.build()
        return JsonLd.compact(JsonDocument.of(converter.toJsonLd().toString().byteInputStream()), JsonDocument.of(MediaType.JSON, context))
            .get().toString()
    }
}
