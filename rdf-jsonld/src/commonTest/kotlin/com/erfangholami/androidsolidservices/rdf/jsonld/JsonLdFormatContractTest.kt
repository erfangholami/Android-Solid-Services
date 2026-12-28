package com.erfangholami.androidsolidservices.rdf.jsonld

import com.erfangholami.androidsolidservices.rdf.RdfFormat
import com.erfangholami.androidsolidservices.rdf.RdfFormatContract

class JsonLdFormatContractTest : RdfFormatContract() {
    override val format: RdfFormat = JsonLdFormat()
    override val relativeDocument: String = """{"@id": "#it", "urn:p": {"@id": "other"}}"""
    override val brokenDocument: String = """{"@id": "#it", "urn:p": """
}
