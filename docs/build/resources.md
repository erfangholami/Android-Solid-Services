---
title: Resources and containers
description: Read, write, change, list, copy and stream everything on a pod - the functions that all other parts of the library use.
tags:
  - resources
  - containers
  - http
---

# Resources and containers

Everything on a pod is a resource: a file, an RDF document, or a container (a folder). This page shows how to
read and write them. All other parts of the library, for example [contacts](contacts.md), use these functions.

## What you can build

- An app that keeps its data on the pod of the user, and not on your server.
- A synchronisation between devices, where no device removes the work of another one.
- An upload and a download of large files that need no memory for the complete file.
- A file browser for a pod.
- A screen that shows only the buttons that the user can use.

## Setup

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.client.Solid

    val resources = Solid.getResourceClient(context)
    ```

    A call gives its value, and it throws a `SolidException` when it fails.

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:resources")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.resources.SolidResourceManager

    val resources = SolidResourceManager.getInstance(authenticator)
    ```

    A call gives a `SolidResult<T>`. Use `getOrThrow()`, or `getOrNull()` when "no value" is normal for you.

Both ways have functions with the same names. The recipes below show the calls through Solid Share. **Direct to
the pod, add `.getOrThrow()` to each call.** Where more is different, the recipe has two tabs.

In the recipes, `storage` is the address of the pod. The [quickstart](../start/quickstart.md#4-find-the-storage)
shows how to find it.

## Recipes

### Write a file

```{ .kotlin .annotate }
resources.ensureContainer(webId, "${storage}notes/")          // (1)!
resources.putRaw(
    webId = webId,
    uri = "${storage}notes/hello.txt",
    contentType = "text/plain",
    body = "Hello from my app".encodeToByteArray(),
)
```

1. Makes the container, and each container above it that is missing. You can call it each time: it does
   nothing when the container is there. Some servers do not make the containers on their own, and then a write
   without this step fails with `404`.

### Read a file

=== "Through Solid Share"

    ```kotlin
    val text = resources.readStream(webId, uri).use { it.stream().readBytes().decodeToString() }
    ```

=== "Direct to the pod"

    ```kotlin
    import com.erfangholami.solidservices.core.io.readBytes

    val text = resources.readStream(webId, uri).getOrThrow()
        .use { it.stream().readBytes().decodeToString() }
    ```

`readStream` keeps the connection open until you close the stream. Use it with `use { }` always.

### Change a file, and keep the work of other devices

Two devices can change the same resource. Without a condition, the second write removes the first one. Read the
ETag of the resource, and give it back as `ifMatch`:

```{ .kotlin .annotate }
val before = resources.head(webId, uri)               // (1)!

resources.putRaw(
    webId = webId,
    uri = uri,
    contentType = "text/plain",
    body = newBody,
    ifMatch = before.etag,                            // (2)!
)
```

1. `head` reads only the headers: the ETag, the content type, the length, the access of the user, and the date
   of the last change. It does not read the content.
2. If another device changed the resource after your `head`, this call fails with `412`. Read the resource
   again. Then join both versions, or ask the user.

`ifMatch = "*"` means "only when the resource is there". Then the call cannot make a new resource.

### Change a part of an RDF document

Use a patch for this. The server does the change in one step, and you do not need to read the document first. When
two devices change different statements, both changes stay.

```kotlin
import com.erfangholami.solidservices.core.rdf.N3Patch
import com.erfangholami.solidservices.core.vocab.VCARD

resources.patch(
    webId = webId,
    uri = profileDocument,
    patch = N3Patch.build {
        where(webId, VCARD.FN, variable = "oldName")
        deleteVar(webId, VCARD.FN, variable = "oldName")
        insertLiteral(webId, VCARD.FN, "New name")
    },
)
```

| Function | Its use |
|---|---|
| `insert`, `delete` | a statement with an address as its value |
| `insertLiteral`, `deleteLiteral` | a statement with a text, a number or a date as its value |
| `where`, `deleteVar` | finds the old value, and removes it. You do not need to know this value. If the document has no old value, or more than one, the server refuses the patch with `409`. |

`N3Patch.fromDiff(original, updated)` makes a patch from two versions of a document.

!!! tip "Not all servers read the same format"
    Some servers accept only N3 Patch, and some accept only SPARQL Update. The library tries the other format
    when the server refuses the first one.

### Read a document as your own type

A document on the pod has statements, and your app wants a class. Write a class for the document:

```kotlin
import com.erfangholami.solidservices.core.http.SolidHeaders
import com.erfangholami.solidservices.core.resource.SolidRDFResource
import com.erfangholami.solidservices.core.vocab.DC
import com.erfangholami.solidservices.rdf.RdfQuad

class NoteRDF(
    identifier: String,
    contentType: String = "text/turtle",
    quads: List<RdfQuad>? = null,
    headers: SolidHeaders? = null,
) : SolidRDFResource(identifier, contentType, quads, headers) {

    var title: String?
        get() = findProperty(DC.TITLE)
        set(value) {
            if (value == null) clearProperties(DC.TITLE) else addQuadLiteral(getIdentifier(), DC.TITLE, value)
        }
}
```

Tell the library about the class one time, before the first read. Then use it:

=== "Through Solid Share"

    ```kotlin
    SolidResourceTypes.registerRdf(NoteRDF::class, ::NoteRDF)

    val note = resources.read(webId, uri, NoteRDF::class.java)
    note.title = "A new title"
    resources.update(webId, note, ifMatch = note.getMetadata().etag)
    ```

=== "Direct to the pod"

    ```kotlin
    SolidResourceTypes.registerRdf(NoteRDF::class, ::NoteRDF)

    val note = resources.read<NoteRDF>(webId, uri).getOrThrow()
    note.title = "A new title"
    resources.update(webId, note, ifMatch = note.getMetadata().etag).getOrThrow()
    ```

- **`registerRdf` is necessary on iOS.** On Android, a class with a public constructor
  `(String, String, List<RdfQuad>, SolidHeaders)` works without it.
- **`create(webId, note)`** writes a new document. It fails when there is already one at this address.
- **The document keeps its format.** When the server sent Turtle, `update` writes Turtle.

These functions of the class read and change the statements:

| Function | Its use |
|---|---|
| `findProperty`, `findAllProperties` | the values of a property of the document |
| `findPropertyForSubject` | the value of a property of another thing in the document |
| `addQuad` | a statement with an address as its value |
| `addQuadLiteral` | a statement with a text, a number or a date as its value |
| `clearProperties` | removes all values of a property |
| `ensureType` | the class of a thing (`rdf:type`) |
| `getAllQuads` | all statements |

`addQuad` and `addQuadLiteral` replace the old value. For more than one value, give them `maxNumber`.

### List a container

```kotlin
val children = resources.listContainer(webId, "${storage}notes/")

children.forEach { child ->
    println("${child.identifier}: ${child.size ?: "no size"}")
}
```

This is one request. Many servers send the size and the date of each file in the same answer. If your server does
not, use `enrichWithHead = true`. Then the library makes one more request for each file.

### Add a file to a folder of another person

`putRaw` and `create` write to an address that you select, and this needs the access *Edit*. With the access *Add*,
the server must select the name:

```kotlin
val address = resources.createInContainer(webId, containerUri, resource)
```

The result is the address of the new resource.

### Copy, move, rename

```kotlin
resources.copy(webId, sourceUri, destinationUri)     // also a complete container
resources.move(webId, sourceUri, destinationUri)     // a copy, and then a delete of the source
resources.rename(webId, sourceUri, "new-name.txt")   // a move to another name in the same container
```

!!! warning "These are more than one step"
    A pod has no transactions. If the connection stops, a part of the files is at the new place, and a part is
    not. `move` removes the source only after a complete copy.

### Stream a large file

These functions do not keep the complete file in memory:

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    // Upload
    contentResolver.openInputStream(selectedFile)?.let { input ->
        resources.writeStream(
            webId = webId,
            uri = "${storage}media/video.mp4",
            contentType = "video/mp4",
            source = input,                    // (1)!
            contentLength = length,
        )
    }

    // Download
    resources.readStream(webId, uri).use { file ->
        file.stream().copyTo(output)
    }
    ```

    1. The library reads the stream one time, and closes it.

    A normal call between two apps has a limit of approximately 1 MB. A stream does not have this limit.

=== "Direct to the pod"

    ```{ .kotlin .annotate }
    // Upload
    resources.writeStream(
        webId = webId,
        uri = "${storage}media/video.mp4",
        contentType = "video/mp4",
        contentLength = length,
        onProgress = { written, total -> render(written, total) },
    ) {
        openFile()                             // (1)!
    }.getOrThrow()

    // Download
    resources.readStream(webId, uri).getOrThrow().use { file ->
        val stream = file.stream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            save(buffer, count)
        }
    }
    ```

    1. A function that opens the file, and not an open stream. If the server asks for a new token, the library
       sends the file again from its start. The stream is an `InputStream` of the package `core.io`: on Android,
       this is `java.io.InputStream`.

### Find out what the user can do

```kotlin
import com.erfangholami.solidservices.core.access.AccessProbe
import com.erfangholami.solidservices.core.access.ShareMode

when (val access = resources.probeAccess(webId, uri)) {
    is AccessProbe.Accessible ->
        if (ShareMode.WRITE in access.modes) showEditButton() else showReadOnly()

    AccessProbe.Denied -> showNoAccess()
}
```

!!! danger "A failure is not a "no""
    When the connection stops, or when the server has a problem, the call fails. It does not give `Denied`. Do
    not show "no access" then: the user would lose buttons that they can use.

### Find out if a resource is there

```kotlin
if (resources.exists(webId, uri)) { /* … */ }
```

Only the answer `404` gives `false`. When the library cannot find it out, the call fails.

### Delete

=== "Through Solid Share"

    ```kotlin
    resources.delete(webId, resource)                     // one resource
    resources.deleteContainer(webId, "${storage}notes/")  // a container with everything in it
    ```

=== "Direct to the pod"

    ```kotlin
    resources.delete(webId, uri).getOrThrow()                  // one resource
    resources.delete(webId, "${storage}notes/").getOrThrow()   // a container with everything in it
    ```

!!! danger "A delete of a container removes everything in it"
    The slash at the end of the address makes the difference. There is no trash on a pod.

### Read and change a profile

=== "Through Solid Share"

    ```kotlin
    val profile = resources.getWebId(webId)
    ```

    This reads the profile document. To change it, use a [patch](#change-a-part-of-an-rdf-document).

=== "Direct to the pod"

    ```kotlin
    import com.erfangholami.solidservices.resources.readProfile
    import com.erfangholami.solidservices.resources.updateProfile

    val profile = resources.readProfile(webId).getOrThrow()
    resources.updateProfile(webId, name = "New name").getOrThrow()
    ```

    A profile can have more than one document. `readProfile` reads all of them. `updateProfile` and `setAvatar` write
    to the one that the user can change.

## How it flows

A change with a condition, through Solid Share:

```mermaid
sequenceDiagram
    autonumber
    participant App as Your app
    participant Client as client
    participant Host as Solid Share
    participant Pod as Pod

    App->>Client: head(webId, uri)
    Client->>Host: head(…)
    Host->>Pod: HEAD /notes/hello.txt
    Pod-->>Host: 200, ETag "abc"
    Host-->>App: SolidMetadata(etag = "abc")

    App->>Client: putRaw(…, ifMatch = "abc")
    Client->>Host: putRaw(…)
    Host->>Pod: PUT, If-Match "abc"
    alt no other device changed it
        Pod-->>Host: 205
        Host-->>App: the call returns
    else another device changed it
        Pod-->>Host: 412
        Host-->>App: the call fails
    end
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `412` | another device changed the resource after your `head` | read it again, join both versions or ask the user, and write again |
| `404` for a write | the container is not there | call `ensureContainer` first |
| `403` for a write into a shared container | the user can add, but not change | use `createInContainer` |
| `409` for `create` | there is already a resource at this address | use `update`, or another address |
| `SolidNotLoggedInException`, `NotAuthenticated` | the account has no session, or the session is over | send the user to the sign-in |
| `NotPermissionException` | the grant of your app does not have this access | ask the user again: see [App access](app-access.md) |
| `TransactionTooLargeException` | more than approximately 1 MB in one call through Solid Share | use `readStream` and `writeStream` |
| "The library does not know the type …" | iOS cannot make an object of your class | call `SolidResourceTypes.registerRdf` before the first read |
| An old version of the resource | another app changed it in the last 5 seconds, and the library still has the old answer in memory | read again after a short time |

All errors, with both names, are on the page [Errors](../reference/errors.md).

## Under the hood

This part tells how the module works with a real pod. You do not need it to use the functions.

<details class="info" markdown id="the-manager-and-the-pod-shape-it-reads-and-writes">
<summary>The manager, and the pod shape it reads and writes</summary>

`SolidResourceManager` is the library's whole conversation with a pod. Every read, write, patch,
delete, container listing, copy and byte stream goes through it, and everything above it — sharing,
notifications, the type index, the data modules — is written in terms of its verbs rather than its
own HTTP requests. It takes a `webId` on every call because a device can hold several authorized
identities at once: the WebID chooses which session signs the request, not which pod is addressed.

It is an interface with thirteen abstract verbs and nine that ship with a working default, so a test
double implements thirteen methods and inherits the rest, and the production manager overrides two of
the defaults with streaming versions. Locations are plain `String` IRIs; the library encodes them at
its own boundary (`encodeIri`, which is idempotent), so callers store decoded identifiers and never
build a URI object at a call site.

#### Pod shape

LDP gives a pod two kinds of thing, and the resource model mirrors them exactly rather than
inventing a third:

| Type | What it is |
|---|---|
| `RDFResource` | An RDF source: triples held in memory as `RdfQuad`s. `getEntity()` writes them in the syntax of `getContentType()`. |
| `NonRDFResource` | A non-RDF source: an opaque byte stream described only by its `Content-Type`. |
| `SolidRDFResource` / `SolidNonRDFResource` | The same, plus the server's `SolidMetadata` parsed from the response headers. |
| `SolidContainer` | An `ldp:BasicContainer`, i.e. a `SolidRDFResource` that also parses its own membership. |
| `WebId`, `PrivateTypeIndex`, index documents, … | Domain subclasses of `RDFResource`; the manager reads any of them by class token. |

A container is identified by a trailing `/`, and that convention is load-bearing: `delete` treats a
URI ending in `/` as a tree to remove recursively, `ensureContainer` walks up by trimming path segments,
and `SolidSourceReference.isContainerByUri()` uses it as the fallback when a listing carries no
`rdf:type`.

#### The container representation

`SolidContainer` builds its child references from the container's own RDF, reading `ldp:contains`
and whatever stat metadata the server chose to include alongside it — `rdf:type`, `stat:size`,
`dcterms:modified`, `stat:mtime`.
That is the entire listing contract: one GET of the container yields the members and, on servers
that enrich, their sizes and modification times, which is why the type is a *reference* rather than
a resource. Anything the server did not volunteer stays `null` until someone HEADs the child.

#### The headers that matter

Solid puts most of its protocol in HTTP headers, and `SolidMetadata.from(headers)` is the single
place they are read. The four that drive behaviour rather than
display:

| Header | Read for | Written by |
|---|---|---|
| `Link: rel="type"` | Is this a storage root (`pim:Storage`)? Is this child a container? | Every `PUT` and `POST` the library makes, declaring the LDP interaction model. |
| `WAC-Allow` | What the caller may do, without writing anything — the basis of `probeAccess`. | — |
| `ETag` | The validator for a conditional write; strong vs weak decides *which* precondition is sent. | `If-Match` on `update`, `putRaw`, `patch`, `delete`. |
| `Accept-Patch` / `Accept-Post` / `Accept-Put` | Surfaced on `SolidMetadata`; PATCH format is settled by negotiation instead (see below). | — |

The request side is not guesswork — the library states the interaction model on every write, exactly
as here:

```kotlin
private fun linkTypeOf(resource: Resource): String {
    val type = when (resource) {
        is SolidContainer -> LDP.BASIC_CONTAINER
        is RDFResource -> LDP.RDF_SOURCE
        else -> LDP.NON_RDF_SOURCE
    }
    return "<$type>; rel=\"type\""
}
```

On the response side, a HEAD of a container carries the headers that the code parses:

```http
Link: <http://www.w3.org/ns/ldp#BasicContainer>; rel="type"
Link: <http://www.w3.org/ns/pim/space#Storage>; rel="type"
WAC-Allow: user="read write", public="read"
Allow: GET, HEAD, OPTIONS, PUT, PATCH, DELETE
ETag: W/"1234-abc"
```

That `W/` prefix is not cosmetic. `getETag()` returns only *strong* tags, because `If-Match` uses the strong comparison function and a weak
validator can never satisfy it — sending one guarantees a 412. `EntityTag.parse` keeps the strength
so callers can tell the two apart.

#### Accept, and the RDF syntaxes

A read of an `RDFResource` asks for the installed RDF syntaxes in their order: Turtle, then JSON-LD,
N-Triples and N-Quads (`SolidRdf.formats.acceptHeader`). A read of any other class sends `*/*`.

The resource keeps the syntax that the server sent. If you read a document, change it and call
`update`, the library writes the same syntax back. A Turtle file thus stays a Turtle file. A resource
that you make yourself is `application/ld+json`, unless you give it another content type.

N3, TriG, RDF/XML and RDF/JSON have no reader. A server that answers with one of them gives a
`SolidError.Malformed` that names the media type, and not an empty document. You can
[add a syntax](rdf.md#replace-or-add-a-syntax), or replace the code of an existing one.

A JSON-LD document can name a remote `@context`. The page about RDF tells
[how the library loads it](rdf.md#read-a-json-ld-document-that-names-a-remote-context).

</details>

<details class="info" markdown id="the-public-surface-in-full">
<summary>The public surface in full</summary>

The thirteen verbs an implementation must provide:

| Verb | Signature that matters |
|---|---|
| `head` | `head(webId, uri): SolidResult<SolidMetadata>` — headers only, no body. |
| `read` | `read(webId, resource, clazz): SolidResult<T>` — the class token picks the codec. |
| `create` | `create(webId, resource): SolidResult<T>` — PUT with `If-None-Match: *`. |
| `update` | `update(webId, newResource, ifMatch, ifUnmodifiedSince): SolidResult<T>` — the conditional PUT. |
| `patch` / `patchRaw` | `patch(webId, uri, patch: N3Patch, ifMatch)` and the pre-serialized `text/n3` twin for IPC. |
| `delete` | `delete(webId, resource)` and `delete(webId, resourceUri, ifMatch): SolidResult<Boolean>`. |
| `putRaw` / `post` | Opaque bodies, for a body that is not made from quads, and for LDN inbox writes. |
| `createInContainer` | `createInContainer(webId, containerUri, resource): SolidResult<String?>` — POST, server allocates the URI. |
| `readPublic` / `headPublic` | Unauthenticated reads, for world-readable documents like foreign WebID profiles. |

The nine that come with a default, so a fake gets them free: `exists`, `ensureContainer`, `probeAccess`, `listContainer`,
`copy`, `move`, `rename`, `readStream`, `writeStream`. The production manager overrides only the
last two, replacing the buffering fallbacks with real streaming.

Three of the defaults exist to stop callers from re-deriving a subtle rule:

- `exists` collapses only a 404 to `false`; a 403, an auth blip or a 5xx stays a `Failure`, because
  "couldn't tell" is not "absent".
- `probeAccess` returns `Accessible`/`Denied` for authoritative answers and a `Failure` for
  indeterminate ones. A reachable resource that advertises no `WAC-Allow` is reported as View.
- `ensureContainer` recurses to the parent before creating, so it works on servers that do not
  auto-create intermediates, and stops at the first ancestor that exists.

#### The reified read

`read` takes a `ResourceClass<T>` because the parser must know what to build. On Android this is the
`Class<T>` of Java, and on iOS the `KClass<T>` of Kotlin. Callers should not have to write class literals.
This function passes the class on, and the call is the same on both platforms:

```kotlin
public suspend inline fun <reified T : Resource> SolidResourceManager.read(
    webId: String,
    uri: String,
): SolidResult<T> = read(webId, uri, resourceClass<T>())
```

The same is there for `readPublic`. These functions add no behaviour.

#### How a read makes the object

`SolidResourceParser.parse` decides what to build from the *requested* class, not from the response.
`SolidResourceTypes` in the module `core` has a function for each resource type. An RDF type gets
the identifier, the content type, the parsed quads and the headers. A file type gets the body in place of
the quads. The modules `sharing-model`, `contacts-model` and `tickets-model` add their own types to this table,
and [your app can add its types too](#read-a-document-as-your-own-type).

On Android, a class that is not in the table also works when it has a public constructor with the parameters
`(String, String, List, SolidHeaders)`. The R8 rules of the library keep these constructors.

#### The rest of the surface

- `StreamingResource`, in the module `http` — an unbuffered body with a `close()` that releases the network
  response; callers use `use { }`.
- `readProfile`, `updateProfile`, `setAvatar` — extension functions over the core verbs. `readProfile` merges the WebID document with every extended profile document it
  links, and reads all of them *unauthenticated*, because a foreign issuer's token is often rejected
  against another pod's profile.
- `SolidResourceManager.getInstance(session)` returns one instance for each session. The `Authenticator` of
  the module `auth` is a session.
- `SolidResourceManager.setHttpTrace(true)` turns on `→ METHOD URI` / `← STATUS METHOD URI` logging under the
  tag `SolidHttp`, with a body excerpt for non-2xx only.

</details>

<details class="info" markdown id="how-it-flows-in-detail">
<summary>How it flows in detail</summary>

#### A conditional write: `casUpdate`

Anything that edits a shared document — a type index, a data-module index, a contact book — goes
through `casUpdate`, and nothing else in the library open-codes read-modify-write. The loop is four steps:

1. **Read** through the caller's own lambda, so the caller keeps its codec and its URI.
2. **Mutate** the in-memory resource. The lambda returns a `Boolean`: `false` means "nothing
   changed", and the write is skipped entirely — an idempotent caller costs zero requests.
3. **Precondition.** The ETag from the *just-read* resource becomes `If-Match`. When the server gave
   only a weak tag, `getETag()` returns `null` and the `Last-Modified` value is sent as
   `If-Unmodified-Since` instead. Never both: a strong validator always
   wins.
4. **Retry on 412.** A `PRECONDITION_FAILED` re-enters the loop — re-reading, so the concurrent
   writer's change is in hand before the mutation is applied again — with a jittered backoff and a
   budget of four attempts. Any other failure returns immediately, because retrying a 403 is just a
   slower 403.

The important property is that the retry re-reads. Two devices adding rows to the same index both
land: the loser of the race sees the winner's row before re-applying its own, which
`CasUpdateTest` pins by asserting both predicates survive.

#### Creating inside a container: PUT versus POST

`create` PUTs to a URI the caller chose, with `If-None-Match: *` so an existing resource is not
silently overwritten. `createInContainer` POSTs the same resource to
the container and lets the **server** mint the URI, using the resource's identifier only to derive a
`Slug` hint (`slugFrom`).

The difference is not stylistic, it is the difference between working and not working on a shared
container. WAC's `acl:Append` permits adding new members but not modifying existing ones; a PUT to a
chosen URI is a write to *that* URI and demands `acl:Write`, so an Append-only recipient is refused
even for a name nobody is using. A POST to the container is an append to the container, which is
exactly the right the grant conveys. So the rule is: own the container, `create`; contributing to
someone else's shared container, `createInContainer` and store whatever `Location` comes back — that
URI, not the one you would have picked, is the resource's identity.

`post` is the untyped sibling, used for LDN inbox writes where the body is an AS2 activity and the
target is an inbox container; it returns the `Location` too.

#### Storage discovery

Several features need "where does this identity keep its data" before they can allocate anything.
`StorageDiscovery.discover` answers in two passes and never guesses a path:

1. Read the profile and take the first `pim:storage`. If the WebID document has none, follow
   `foaf:isPrimaryTopicOf` / `rdfs:seeAlso` into the extended profile documents and look there.
2. Failing that, walk up from the WebID document's own container, HEADing each ancestor and stopping
   at the first that advertises `Link: rel="type" <pim:Storage>`, bounded to 32 hops.

Returning `null` is a real answer, and callers treat it as one — `requireStorage` in the data-module
toolkit throws with the WebID in the message rather than allocating somewhere plausible.

#### Reads go through a short-lived cache

GET and HEAD pass through `SolidResponseCache` keyed by principal, method, URL and `Accept`. Fresh entries are served directly;
stale ones are revalidated with `If-None-Match` (or `If-Modified-Since`), and a `304` refreshes the
stored entry rather than re-downloading it. Concurrent callers for the same key single-flight onto
one request. TTL is 5 seconds for data and 60 for things that rarely move — WebID profiles and
`.acl`/`.acr` documents (`ttlFor`). Responses carrying `no-store` or `Vary: *` are
never stored, and 404/410 evicts.

Every write invalidates the target **and its parent container**, because a create or delete changes
the parent's `ldp:contains` listing as much as it changes the resource. A 412 invalidates too — a failed precondition means the cached
validator is already wrong.

One behaviour to know about listings: the production `read` of a container HEADs each child
concurrently to fill `headMetadata`, so
`listContainer(enrichWithHead = false)` is a single GET only over an implementation whose `read`
does not enrich — which is what the fake in `ContainerVerbsTest` pins. The recursive delete
path deliberately bypasses that by calling the HTTP client's `get` directly rather than `read`.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

Every verb returns `SolidResult<T>`: `Success(value)` or `Failure(SolidError)`, and never a thrown
domain exception, a nullable "maybe it worked", or an empty success. `SolidError` carries a stable `SolidErrorCode` to
branch on, a developer-facing message that is explicitly *not* an end-user string, the `httpStatus`
when a server answered, a `retryable` hint and the `cause`. Statuses are classified in exactly one
place, `SolidError.fromHttp`, and throwables in `fromThrowable`; cancellation is rethrown rather than converted, at every catch site.

**404 means absent, and only that.** `exists` reports `false`, `probeAccess` reports `Denied`, the
recursive delete treats a missing child as already deleted,
and the data-module layer's tolerant delete calls it success. No other status is folded into
absence.

**Weak-ETag servers.** Node Solid Server emits only weak validators for RDF, so an `If-Match` there
fails 100% of the time. Rather than sending a doomed precondition or dropping to an unconditional
write, `casUpdate` falls back to `If-Unmodified-Since` — one-second granularity optimistic
concurrency instead of none. `CasUpdateTest` runs the whole loop against a pod that emits
`W/"…"` and asserts the fallback header is what went out.

**412 is surfaced, not translated** — except in `create`, where a 412 from `If-None-Match: *` means
the resource already exists, and is reported as `409 Conflict` because that is what actually
happened.

**Redirects, and re-signing DPoP.** The HTTP engine of each platform gives back a redirect as an answer,
and the library follows it itself, up to five hops. It has to: a
DPoP proof is bound to the method and URL it was minted for, so a proof carried over to the new
`Location` would be rejected. Each hop rebuilds the auth headers for the URI it is about to request, and credentials are attached only while the hop stays on the origin the
request started at — a cross-origin redirect is followed anonymously rather than leaking a
token to whatever host the `Location` named. A 303 on a non-GET/HEAD request becomes a GET with the
body dropped, per HTTP. `SolidHttpClientTest` pins both halves.

**The 401 classifier.** A 401 answers two unrelated questions with one status, and the library
refuses to conflate them:

| `WWW-Authenticate` says | Classified as | Response |
|---|---|---|
| `use_dpop_nonce` (and no token complaint) | `NonceStale` | Retry with the server's nonce. No refresh. |
| `invalid_token` / `expired_token` | `TokenExpired` | Force one token refresh, then retry. |
| `insufficient_scope` / `invalid_request` | `NotAuthorized` | Return the 401. Refreshing cannot change the answer. |
| Nothing machine-readable | `Unspecified` | Refresh **only** if the request was against the identity's own origin. |

That last row is the one that matters. A bare 401 from a foreign pod is an authorization outcome, not
an expiry: a server that meant "your token is stale" would have said so. Treating it as expiry turns
every cross-pod read of a resource you cannot see into refresh traffic — which rate-limits a healthy
token, and on providers that revoke a refresh-token family when a token is replayed, kills the
session outright. So `warrantsTokenRefresh(requestIsOwnOrigin)` returns `false` there, and the
manager logs "401 kept as authorization outcome" instead of spending a refresh. A refresh is attempted at most once per request, and the whole retry
budget is three attempts.

**PATCH format negotiation, in both directions.** The Solid Protocol makes `text/n3` the mandatory
PATCH format; Inrupt ESS deployments advertise only SPARQL Update and answer 415 for N3. So `patch`
sends `application/sparql-update` first and retries as `text/n3` on a 415, while `patchRaw` — whose body arrived as N3 text across the AIDL
boundary — sends N3 first and retries as SPARQL, translating via `N3PatchConverter`. When the converter cannot read a document with confidence it returns `null` and the
server's original 415 is kept, rather than a guessed rewrite being sent. A 403 is never reinterpreted as a media
type problem.

**Recursive delete.** Children are deleted with bounded concurrency (6) and each transient
failure — 408, 429, 5xx, or no response at all — is retried up to four times with exponential
backoff. If any child still fails, the container is
**left intact** and a 409 naming the count is returned, because a half-emptied container the caller
believes is gone is worse than a container that is still there.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **`SolidResourceManager` is an interface, and most of it is defaults.** A fake implements thirteen
  methods; `casUpdate`, `probeAccess`, `copy`, `ensureContainer` and the rest then run their real
  logic over it. Every resource test in the library is written this way, which is why they exercise
  the shipped code paths rather than a re-implementation.
- **`HttpEngine` is the port to the network.** `OkHttpEngine` is the adapter for Android, and
  `UrlSessionEngine` is the adapter for iOS. `HttpEngineTest` runs the same tests with each of them. The
  port has the annotation `@InternalSolidApi` for now.
- **`SolidHttpClient(auth, engine)`** takes a `SolidSession`, so a test can observe the DPoP/refresh
  behaviour without an identity provider, against a small server inside the test (`LocalServer`).
- **`SolidHttpClient.cacheEnabled`** and **`setHttpTrace`** are the two runtime switches: the first
  lets a test see every request, the second is for diagnosing a bare 401/403/404 in the field.
- **Resource subclasses are the codec seam.** Any `RDFResource` subclass can be read by its class. Register
  it with `SolidResourceTypes`; on Android, the four-argument constructor is enough.
- **The profile functions and the reified reads are extension functions**, not interface members, which is
  the intended shape for new conveniences: they compose the verbs, so they cannot drift from them
  and cost nothing to a fake.
- **The IPC surface mirrors this API** — `SolidResourceClient` in the module `client` exposes the same
  verbs across AIDL, including `probeAccess`, which is why `AccessProbe` is `Parcelable` and lives in
  `core` and not in `resources`.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

They are in the modules `http` and `resources`, and they run on the JVM and on iOS. A part of them checks the
behaviour with a fake manager, and a part checks the requests with a small server (`LocalServer`).

| File | What it pins |
|---|---|
| `CasUpdateTest` | The whole conditional-write contract: strong ETag on the first attempt; the weak-ETag fallback to `If-Unmodified-Since`; re-read-and-retry on 412 preserving the concurrent writer's change; no write at all when `mutate` returns `false`; and a `PRECONDITION_FAILED` once the budget is spent. |
| `ContainerVerbsTest` | Listing over an unenriched `read` costs zero HEADs; `copy` duplicates bytes verbatim and leaves the source; a container tree is recreated in full; `move` copies then deletes; `rename` lands on a sibling URI. |
| `ProbeAccessTest` | `WAC-Allow` modes and owner; no header means View; 403/404 are `Denied`; a 5xx is a `Failure`, **not** `Denied`; an empty mode list is `Denied`. |
| `SolidResourceManagerCapabilitiesTest` | `exists` on present and absent; `ensureContainer` creating the missing ancestor chain and doing nothing when the target is there. |
| `StreamingFallbackTest` | The interface defaults: `writeStream` buffers and delegates to `putRaw` with progress; `readStream` wraps a buffered read. |
| `ProfileOperationsTest` | The extended-profile merge, the safe-replace patch, the no-op when nothing is passed, the avatar upload, and that the reified read forwards to the token overload. |
| `SolidHttpClientTest` | The wire: a nonce 401 retried without a refresh; an `expired_token` 401 refreshed exactly once; a persistent 401 returned rather than looped; a quoted `If-Match`; same-origin redirects re-signed and cross-origin redirects stripped of credentials; both PATCH fallbacks; streaming GET/PUT including re-opening the source on retry; the `Location` from a POST. |
| `AuthChallengeTest` | The classifier one row at a time. The foreign-origin case is named `a bare 401 from a foreign pod is a denial, not an expiry`, and its assertion message records why the rule exists: "this is the cross-pod read that produced the refresh storm". |
| `N3PatchConverterTest.kt` | Round-tripping the N3 documents the library itself emits into SPARQL, and refusing — rather than guessing at — ambiguous or unterminated ones. |
| `SolidResponseCacheTest`, `SolidResponseCacheCancellationTest` | Freshness, 304 revalidation, LRU eviction, per-principal isolation, separate HEAD and GET entries, `no-store`/oversize/error responses staying uncached, concurrent identical reads coalescing into one fetch, and a cancelled single-flight follower throwing instead of busy-spinning. |

Two fixtures of the module `testing` carry the rest: `InMemoryPodResourceManager` (a
map-backed pod that records `rawPuts`, `patches` and `deletedUris`, and can be told to fail specific
deletes) and `FakeSolidResourceManager` (lambda-per-verb, for tests that only care about one call).

</details>

<details class="info" markdown id="specifications-implemented">
<summary>Specifications implemented</summary>

- [Solid Protocol](https://solidproject.org/TR/protocol) — resource identity, auxiliary resources
  via `Link: rel="acl"`, storage discovery through `pim:Storage`, and the `solid:owner` link.
- [Linked Data Platform](https://www.w3.org/TR/ldp/) — the RDF-source/non-RDF-source split the model
  mirrors, `ldp:contains`, and the interaction model declared by `Link: rel="type"` on create.
- [RFC 9110 §13, Conditional Requests](https://www.rfc-editor.org/rfc/rfc9110#section-13) —
  `If-Match`, `If-None-Match`, `If-Unmodified-Since`, and the strong comparison function that makes
  a weak ETag useless for `If-Match`. This is the whole basis of `casUpdate`'s fallback.
- [Solid Protocol §N3 Patch](https://solidproject.org/TR/protocol#n3-patch) — the mandatory PATCH
  format, which `N3Patch` builds and serializes. SPARQL Update is **not** a Solid requirement; the
  library sends it because deployments demand it, and negotiates back to N3 on a 415.
- [Web Access Control](https://solidproject.org/TR/wac) — the `WAC-Allow` header `probeAccess`
  reads, and the `acl:Append`-versus-`acl:Write` distinction that makes `createInContainer` a
  separate verb.
- [RDF 1.1 Turtle](https://www.w3.org/TR/turtle/), [N-Triples](https://www.w3.org/TR/n-triples/),
  [N-Quads](https://www.w3.org/TR/n-quads/) and
  [JSON-LD 1.1](https://www.w3.org/TR/json-ld11-api/) — read and write, in pure Kotlin. The W3C test
  suites run with the unit tests of `rdf-turtle` and `rdf-jsonld`. For JSON-LD this is the `toRdf`
  suite, without `expandContext`, generalized RDF and the JSON-LD 1.0 mode.

</details>
