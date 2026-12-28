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
<summary>The manager, and what it reads and writes</summary>

`SolidResourceManager` does each read and each write of the library in a pod. Sharing, the inbox, the type index and
the data modules use its functions, and they make no HTTP request of their own.

Each call has a `webId`, because a device can have more than one account. The WebID selects the session that signs
the request. It does not select the pod.

The manager is an interface. It has 13 abstract functions, and 9 functions with a default. A test thus writes only
the 13 functions.

An address is a plain `String`. The library escapes it before each request, and it does not escape an address two
times. Your app can keep the decoded addresses, and it never needs a URI object.

#### What is on a pod

The Linked Data Platform has two kinds of resources, and the types of the library are the same:

| Type | What it is |
|---|---|
| `RDFResource` | An RDF document: a list of `RdfQuad`. `getEntity()` writes them in the syntax of `getContentType()`. |
| `NonRDFResource` | Any other file: bytes and a content type. |
| `SolidRDFResource`, `SolidNonRDFResource` | The same, with the `SolidMetadata` from the headers of the answer. |
| `SolidContainer` | A container. It is a `SolidRDFResource` that also knows its members. |
| `WebId`, `PrivateTypeIndex`, … | An RDF document with functions for one purpose. |

The address of a container ends with `/`, and the library uses this rule:

- `delete` removes a container with everything in it when the address ends with `/`.
- `ensureContainer` finds the parent container in the address.
- `SolidSourceReference.isContainerByUri()` helps when a server does not send the type of a member.

#### The container representation

The RDF of a container names its members with `ldp:contains`. Many servers also write the type, the size and the date
of each member: `rdf:type`, `stat:size`, `dcterms:modified` and `stat:mtime`.

One request thus gives the complete list. `SolidContainer` has a `SolidSourceReference` for each member, and not the
member itself. A value that the server did not send is `null`.

#### The important headers

Solid uses HTTP headers for most of its protocol. `SolidMetadata.from(headers)` reads all of them. These have an
effect on what the library does:

| Header | What it tells | When the library sends it |
|---|---|---|
| `Link: rel="type"` | Is this a storage, or a container? | with each new resource |
| `WAC-Allow` | What can the user do here? `probeAccess` uses it. | – |
| `ETag` | The version of the resource. | as `If-Match`, with `update`, `putRaw`, `patch` and `delete` |
| `Accept-Patch`, `Accept-Post`, `Accept-Put` | Which formats does the server accept? The library only gives them to your app. | – |

With each write of a resource, the library tells the server its type:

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

The answer to a `HEAD` of a container has these headers:

```http
Link: <http://www.w3.org/ns/ldp#BasicContainer>; rel="type"
Link: <http://www.w3.org/ns/pim/space#Storage>; rel="type"
WAC-Allow: user="read write", public="read"
Allow: GET, HEAD, OPTIONS, PUT, PATCH, DELETE
ETag: W/"1234-abc"
```

The mark `W/` in front of an ETag means that the tag is *weak*. `If-Match` never accepts a weak tag, thus a write with
it always gives `412`. `getETag()` returns only a strong tag, and `EntityTag.parse` shows if a tag is weak.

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

An implementation must have these 13 functions:

| Function | What it does |
|---|---|
| `head` | Gets only the headers. |
| `read` | Reads a resource as an object of the class that you name. |
| `create` | Writes a new resource, with `PUT` and `If-None-Match: *`. |
| `update` | Writes a resource again. It can have a condition: `ifMatch` or `ifUnmodifiedSince`. |
| `patch`, `patchRaw` | Changes a part of an RDF document. `patchRaw` takes the text of an N3 Patch. |
| `delete` | Deletes an object of your app, or an address. The second one can have a condition. |
| `putRaw` | Writes bytes to an address. |
| `post` | Sends bytes to a container, for example a message to an inbox. |
| `createInContainer` | Puts a resource into a container. The server selects the address, and the function returns it. |
| `readPublic`, `headPublic` | Read without an account, for example the profile of a different person. |

Nine functions have a default: `exists`, `ensureContainer`, `probeAccess`, `listContainer`, `copy`, `move`, `rename`,
`readStream` and `writeStream`. The real manager replaces `listContainer`, `readStream` and `writeStream`. The defaults of
the last two keep the complete file in memory.

Three of these functions have a rule that is easy to get wrong:

- `exists` gives `false` only for a `404`. For a `403`, a `5xx` or a problem with the sign-in, it gives a failure,
  because nobody knows then if the resource is there.
- `probeAccess` gives `Accessible` or `Denied` when the server gave a clear answer. In all other cases, it gives a
  failure. When a server sends no `WAC-Allow`, the result is View.
- `ensureContainer` makes the parent containers first, because not all servers do this. It stops at the first
  container that is there.

#### The read with a type parameter

`read` takes a `ResourceClass<T>`, because the parser must know what to make. On Android this is the `Class<T>` of Java,
and on iOS the `KClass<T>` of Kotlin. This function gets the class from the type parameter, thus the call is the same on
both platforms:

```kotlin
public suspend inline fun <reified T : Resource> SolidResourceManager.read(
    webId: String,
    uri: String,
): SolidResult<T> = read(webId, uri, resourceClass<T>())
```

`readPublic` has the same function.

#### How a read makes the object

`SolidResourceParser.parse` decides what to build from the *requested* class, not from the response.
`SolidResourceTypes` in the module `core` has a function for each resource type. An RDF type gets
the identifier, the content type, the parsed quads and the headers. A file type gets the body in place of
the quads. The modules `sharing-model`, `contacts-model` and `tickets-model` add their own types to this table,
and [your app can add its types too](#read-a-document-as-your-own-type).

On Android, a class that is not in the table also works when it has a public constructor with the parameters
`(String, String, List, SolidHeaders)`. The R8 rules of the library keep these constructors.

#### The rest of the surface

- `StreamingResource`, in the module `http`, is a file that is not in memory. `close()` ends the connection, thus use it
  with `use { }`.
- `readProfile`, `updateProfile` and `setAvatar` are extension functions. `readProfile` joins the WebID document with
  the other documents of the profile. It reads all of them *without an account*, because a pod often refuses the token
  of a different provider.
- `SolidResourceManager.getInstance(session)` returns one instance for each session. The `Authenticator` of the module
  `auth` is a session.
- `SolidResourceManager.setHttpTrace(true)` writes each request and each answer to the log, with the tag `SolidHttp`.
  It writes a part of the body only for an answer that is not a success.

</details>

<details class="info" markdown id="how-it-flows-in-detail">
<summary>How the functions work</summary>

#### A safe change: `casUpdate`

All code of the library that changes a shared document uses `casUpdate`. Examples are the type index and the index of a
data module. The function has four steps:

1. **Read.** The caller gives a function that reads the document.
2. **Change.** The caller changes the document in memory. When the function returns `false`, nothing changed, and the
   library sends no request.
3. **Write with a condition.** The strong ETag from the read becomes `If-Match`. When the server gave only a weak tag,
   the date of the last change becomes `If-Unmodified-Since`. The library never sends both.
4. **Try again after a `412`.** The library starts again with the read, after a short time. It makes four attempts.
   All other failures return immediately, because a second attempt cannot help.

The new read is the important part. Two devices can add a line to the same index at the same time. The second device
reads the line of the first one before it adds its own, thus both lines stay.

#### A new resource: PUT or POST

`create` sends a `PUT` to the address that your app selects. The header `If-None-Match: *` protects a resource that is
already there.

`createInContainer` sends a `POST` to the container, and the **server** selects the address. The library sends the last
part of your address as a `Slug`, and a server can use this as the name.

In a container of another person, this difference is important. With the access *Add* (`acl:Append`), a user can add
members to a container, but cannot write to an address. A `PUT` needs `acl:Write`, thus the server refuses it, also for
a new name. A `POST` needs only `acl:Append`.

Thus use `create` in your own containers. In a shared container, use `createInContainer`, and keep the address that it
returns.

`post` sends any body, for example a message to an inbox. It also returns the new address.

#### How the library finds the storage

Some functions must know where the pod of a user is. `StorageDiscovery.discover` does not guess. It looks in two places:

1. The profile, for the first `pim:storage`. When the WebID document has none, the library looks into the documents that
   `foaf:isPrimaryTopicOf` and `rdfs:seeAlso` name.
2. The containers above the WebID document. The first one with the header `Link: <…#Storage>; rel="type"` is the storage.
   The library looks at 32 addresses at most.

When the library finds no storage, the result is `null`. A data module then gives an error with the WebID, and it writes
nothing.

#### The cache for reads

The library keeps the answers to `GET` and `HEAD` for a short time. This is 5 seconds, and 60 seconds for a WebID document.
Each account has its own answers. A change of the access rules does not use these answers: it always asks the server.

After this time, the library asks the server with `If-None-Match` or `If-Modified-Since`. A `304` makes the old answer
valid again. When some callers want the same resource at the same time, the library sends one request for all of them.

It never keeps an answer with `no-store` or `Vary: *`. A `404` or a `410` removes the old answer.

Each write removes the answers for the resource **and for its container**, because the list of the container also changes.
A `412` removes them too: it shows that the old answer is wrong.

When you `read` a `SolidContainer`, the library also sends a `HEAD` for each member, to get its headers. `listContainer`
does this only with `enrichWithHead = true`. Thus use `listContainer` when the names, the sizes and the dates are enough.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

Each function returns a `SolidResult<T>`: a `Success` with the value, or a `Failure` with a `SolidError`. It never throws an
error of the pod.

A `SolidError` has a `code` that your app can use for a decision. It also has the HTTP status, `retryable`, and the
`cause`. Its `message` is a text for a developer, and not for a user.

`SolidError.fromHttp` and `SolidError.fromThrowable` make all errors, thus the same problem always gives the same code. A
cancelled coroutine stays cancelled: the library does not change this into an error.

**Only a `404` means that a resource is not there.** `exists` gives `false`, and `probeAccess` gives `Denied`. A delete of a
container counts a member with a `404` as deleted. No other status has this meaning.

**Servers with weak ETags.** Node Solid Server gives only weak tags for RDF documents, and `If-Match` never accepts them.
`casUpdate` then uses `If-Unmodified-Since`. This condition is less exact, because the date has no parts of a second. But
it is better than no condition.

**A `412` stays a `412`,** with one exception. `create` sends `If-None-Match: *`, and a `412` then means that the resource is
already there. The library gives `409 Conflict` for this.

**Redirects.** The library follows a redirect itself, five times at most. The HTTP engines of the platforms cannot do this,
because a DPoP proof is only for one method and one address. The library thus makes a new proof for each address.

It sends the credentials only to the origin of the first address. When a redirect leads to a different server, this server
gets no token. After a `303`, the library continues with `GET` and without a body.

**The two meanings of a `401`.** It can mean "your token is too old" or "you must not see this". The library looks at the
header `WWW-Authenticate` to find the difference:

| `WWW-Authenticate` has | Name in the code | What the library does |
|---|---|---|
| `use_dpop_nonce`, and nothing about the token | `NonceStale` | tries again with the nonce of the server |
| `invalid_token` or `expired_token` | `TokenExpired` | gets a new token one time, and tries again |
| `insufficient_scope` or `invalid_request` | `NotAuthorized` | returns the `401` |
| no reason | `Unspecified` | gets a new token **only** when the resource is on the server of the WebID |

The last line is important. A `401` without a reason from the pod of a different person normally means "no access". A new
token does not help then.

If the library got a new token for each of these answers, a provider could block the account for some time. Some providers
even end the session. `warrantsTokenRefresh` has this rule. The library makes three attempts for one request at most, and
it gets a new token only one time.

**The two formats of a patch.** The Solid Protocol says that each server must accept N3 Patch (`text/n3`). But some servers of
Inrupt accept only SPARQL Update, and they answer `415` for N3.

- `patch` sends SPARQL Update first, and N3 after a `415`.
- `patchRaw` gets a text in N3 and sends it first. After a `415`, `N3PatchConverter` changes it to SPARQL Update.

When the converter does not understand the text completely, it does not guess. The app then gets the `415` of the server.

**The delete of a container.** The library deletes the members first, six at the same time. After a `408`, a `429`, a `5xx` or
no answer, it tries again: four attempts for each member, with more time between them.

When it cannot delete a member, it does **not** delete the container. The app gets a `409` with the number of these
members.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **`SolidResourceManager` is an interface.** A fake for a test needs only 13 functions. `casUpdate`, `probeAccess`, `copy`,
  `ensureContainer` and the others then run with their real code.
- **`HttpEngine` is the port to the network.** `OkHttpEngine` is the adapter for Android, and `UrlSessionEngine` is the
  adapter for iOS. `HttpEngineTest` runs the same tests with each of them. The port has the annotation `@InternalSolidApi`
  for now.
- **`SolidHttpClient(auth, engine)`** takes a `SolidSession`. Thus a test needs no provider, only a small server inside the
  test (`LocalServer`).
- **`SolidHttpClient.cacheEnabled`** and **`setHttpTrace`** are switches. The first one lets a test see each request. The
  second one helps to find the reason of a `401`, a `403` or a `404`.
- **Your own types.** `read` can make each class that extends `RDFResource`. Register the class with `SolidResourceTypes`.
  On Android, a constructor with four parameters is enough.
- **Extension functions.** The profile functions are not in the interface, because they only use its functions. Make new
  helpers in the same way: then each fake has them too.
- **The same functions over IPC.** `SolidResourceClient` in the module `client` has the same functions. `AccessProbe` thus
  is `Parcelable`, and it is in the module `core`.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

They are in the modules `http` and `resources`, and they run on the JVM and on iOS. Some of them use a fake manager, and some
of them check the requests with a small server (`LocalServer`).

| File | What it checks |
|---|---|
| `CasUpdateTest` | `casUpdate`: the condition with a strong and with a weak ETag, and the new read after a `412`. Without a change, there is no write. |
| `ContainerVerbsTest` | `listContainer`, `copy`, `move` and `rename`. A copy has the same bytes, and a `move` deletes only after the copy. |
| `ProbeAccessTest` | `probeAccess`: the levels from `WAC-Allow`, `403` and `404` as `Denied`, and a `5xx` as a failure. |
| `SolidResourceManagerCapabilitiesTest` | `exists`, and `ensureContainer` with parent containers that are not there. |
| `StreamingFallbackTest` | The defaults of `readStream` and `writeStream`. |
| `ProfileOperationsTest` | The join of the profile documents, the patch for a change, and the upload of the picture. |
| `SolidResourceManagerImplementationTest`, `StorageDiscoveryTest` | The list and the delete of a container, and the search for the storage. |
| `SolidHttpClientTest` | The requests: the nonce, a new token, `If-Match`, redirects without credentials for a different server, both formats of a patch, and streams. |
| `AuthChallengeTest` | Each line of the table about the `401`. |
| `N3PatchConverterTest` | The change from N3 to SPARQL Update, and the texts that the converter must refuse. |
| `SolidResponseCacheTest`, `SolidResponseCacheCancellationTest` | The cache: its times, `304`, one request for more callers, and separate answers for each account. |
| `HttpEngineTest` | Each adapter for the network, with the same tests. |

Two helpers are in the module `testing`. `InMemoryPodResourceManager` is a pod in memory. It records each write, and it can
refuse a delete. `FakeSolidResourceManager` takes one function for each call that the test needs.

</details>

<details class="info" markdown id="specifications-implemented">
<summary>Specifications implemented</summary>

- [Solid Protocol](https://solidproject.org/TR/protocol): the resources, the containers, the storage and its owner.
- [Linked Data Platform](https://www.w3.org/TR/ldp/): the two kinds of resources, `ldp:contains`, and the header
  `Link: rel="type"`.
- [RFC 9110, section 13](https://www.rfc-editor.org/rfc/rfc9110#section-13): `If-Match`, `If-None-Match` and
  `If-Unmodified-Since`. It also says why a weak ETag cannot work with `If-Match`.
- [Solid Protocol, N3 Patch](https://solidproject.org/TR/protocol#n3-patch): the format that each server must accept. SPARQL
  Update is not a part of this specification. The library sends it because some servers need it.
- [Web Access Control](https://solidproject.org/TR/wac): the header `WAC-Allow`, and the difference between `acl:Append` and
  `acl:Write`.
- [RFC 9449](https://www.rfc-editor.org/rfc/rfc9449): a DPoP proof is only for one method and one address.
- [RDF 1.1 Turtle](https://www.w3.org/TR/turtle/), [N-Triples](https://www.w3.org/TR/n-triples/),
  [N-Quads](https://www.w3.org/TR/n-quads/) and [JSON-LD 1.1](https://www.w3.org/TR/json-ld11-api/): the module `rdf-turtle`
  and the module `rdf-jsonld` read and write them. The page [RDF, Turtle and JSON-LD](rdf.md) has the details.

</details>
