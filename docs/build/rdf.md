---
title: RDF
description: Read and write Turtle, N-Triples, N-Quads and JSON-LD in pure Kotlin, with or without a pod - and replace a parser with your own.
tags:
  - rdf
  - turtle
  - json-ld
---

# RDF

A Solid pod stores its data as RDF. Three small modules read and write it. They are pure Kotlin, they need no
other module of this library, and they know nothing about Solid. Thus you can use them in any project for
Android, iOS or the JVM.

| Module | What it has |
|---|---|
| `rdf-core` | the types: `RdfQuad`, `Iri`, and the interface `RdfFormat` for a syntax. It has no parser. |
| `rdf-turtle` | Turtle 1.1, N-Triples and N-Quads |
| `rdf-jsonld` | JSON-LD 1.1 |

You use a pod with `resources` or `client`? Then the modules are already in your app, and the library uses them
for you. Read [Replace or add a syntax](#replace-or-add-a-syntax) when you want to change what it uses.

## Add the modules

```kotlin title="build.gradle.kts"
dependencies {
    --8<-- "bom.kts"
    implementation("com.erfangholami.solidservices:rdf-turtle")
    implementation("com.erfangholami.solidservices:rdf-jsonld")
}
```

Each of them brings `rdf-core`.

## Recipes

### Read a document

```kotlin
import com.erfangholami.solidservices.rdf.RdfFormats
import com.erfangholami.solidservices.rdf.RdfReadOptions
import com.erfangholami.solidservices.rdf.jsonld.JsonLdFormat
import com.erfangholami.solidservices.rdf.turtle.TurtleFormat

val formats = RdfFormats(TurtleFormat(), JsonLdFormat())

val quads = formats.read(
    document = text,
    mediaType = "text/turtle",                     // for example from the header Content-Type
    options = RdfReadOptions(baseIri = address),   // the document can have relative addresses
)
```

You get a list of `RdfQuad`. A quad has a subject, a predicate and an object, all as text:

```kotlin
val name = quads.firstOrNull { it.predicate == "http://xmlns.com/foaf/0.1/name" }?.`object`
```

When `datatype` or `language` has a value, the object is a text or a number. In all other cases it is an
address, or a blank node that starts with `_:`.

### Write a document

```kotlin
import com.erfangholami.solidservices.rdf.RdfQuad
import com.erfangholami.solidservices.rdf.RdfWriteOptions

val quads = listOf(
    RdfQuad(
        subject = "https://alice.pod.example/profile/card#me",
        predicate = "http://xmlns.com/foaf/0.1/name",
        `object` = "Alice",
        datatype = "http://www.w3.org/2001/XMLSchema#string",
    ),
)

val turtle = formats.write(
    quads = quads,
    mediaType = "text/turtle",
    options = RdfWriteOptions(prefixes = mapOf("foaf" to "http://xmlns.com/foaf/0.1/")),
)
```

### Read a JSON-LD document that names a remote context

The readers never use the network. When a document needs another one, the reader throws a
`RdfDocumentRequiredException` with its address. Get the document, and read again:

```kotlin
val contexts = mutableMapOf<String, String>()

fun read(text: String): List<RdfQuad> = try {
    formats.read(text, "application/ld+json", RdfReadOptions(address, RdfDocumentSource { contexts[it] }))
} catch (e: RdfDocumentRequiredException) {
    contexts[e.iri] = downloadContext(e.iri)
    read(text)
}
```

The Activity Streams 2.0 context is a part of `rdf-jsonld`, because each notification of a pod uses it.

!!! warning "Do not load each address"
    The author of a document chooses the address of a context. Accept only `https`, set a limit for the size,
    and stop after some documents. With `resources`, the library does this for you.

## Replace or add a syntax

All modules of this library use one set of syntaxes: `SolidRdf.formats` in `core`. You can replace the code of
one syntax, or add a new one, and you change nothing in this library:

1. Implement `RdfFormat` from `rdf-core`. Give it its media types, a reader, and a writer if it can write.
2. Install it at the start of your app, before the first call.

    ```kotlin
    import com.erfangholami.solidservices.core.rdf.SolidRdf

    SolidRdf.install(SolidRdf.defaults + MyTurtleFormat())
    ```

A format with a media type that is already in the set replaces the old one, and it keeps the place of the old
one. A format with a new media type goes to the end.

The order of the set is also the order in which the library asks a server: Turtle, then JSON-LD, N-Triples
and N-Quads. You can change it. This line asks each server for JSON-LD first:

```kotlin
SolidRdf.install(
    RdfFormats(SolidRdf.defaults.formats.sortedByDescending { "application/ld+json" in it.mediaTypes }),
)
```

A reader must obey these rules:

- It does not use the network. If it needs a remote document, it asks `options.documents`, and it throws a
  `RdfDocumentRequiredException` when the answer is `null`.
- It keeps no state between two calls, because the library calls it from many threads.
- Its error message shows no data of the document. It names the line and the column.
- It has a limit for the depth of its recursion.

## Problems

| What you see | Why | What to do |
|---|---|---|
| `RdfSyntaxException` | the text is not correct in this syntax | the message names the line and the column |
| `UnsupportedRdfFormatException` | no format of the set has this media type, for example `application/rdf+xml` | ask the server for Turtle, or add a format |
| `RdfDocumentRequiredException` | a JSON-LD document needs a remote context | see [the recipe](#read-a-json-ld-document-that-names-a-remote-context) |
| `RdfException` from a writer | the syntax cannot express the data, for example a named graph in Turtle | use N-Quads or JSON-LD |

All of them are `RdfException`s.

## Under the hood

<details class="info" markdown id="strict-and-normal">
<summary>Strict and normal reading</summary>

Real pods have documents that are not fully correct, for example an address with a space in it. A normal
reader accepts such small faults. `TurtleFormat(strict = true)` and `JsonLdFormat(strict = true)` accept only
what the specification allows.

</details>

<details class="info" markdown id="what-a-round-trip-keeps">
<summary>What a document loses when you read and write it</summary>

A `RdfQuad` is one statement. The comments, the prefixes and the order of the text of a document are not in
the statements, thus a document that you write again looks different. It says the same.

- The writer for Turtle puts the statements of one subject together, and it uses the prefixes that you give.
- The writer for JSON-LD makes a flat document: one object for each subject.
- A list of RDF stays a list of blank nodes. No writer uses the short form `( … )`.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

The test suites of the W3C run with the unit tests of the modules. In the strict mode, the modules pass each
test for Turtle (313), N-Triples (70) and N-Quads (87). For JSON-LD they pass 448 of the 468 tests of
`toRdf`. The other 20 tests are for `expandContext`, for generalized RDF, and for the old mode of JSON-LD 1.0.

`LayeringTest` makes sure that only one file of the library names the two parsers: `SolidRdf.kt`.

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [RDF 1.1 Concepts](https://www.w3.org/TR/rdf11-concepts/)
- [Turtle](https://www.w3.org/TR/turtle/), [N-Triples](https://www.w3.org/TR/n-triples/) and
  [N-Quads](https://www.w3.org/TR/n-quads/)
- [JSON-LD 1.1 Processing Algorithms](https://www.w3.org/TR/json-ld11-api/)
- [RFC 3986](https://datatracker.ietf.org/doc/html/rfc3986): how a relative address becomes a complete one

</details>
