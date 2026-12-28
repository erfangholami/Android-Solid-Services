---
title: Type index
description: How an app finds data on a pod by its type, and not by its path.
tags:
  - type index
  - discovery
---

# Type index

A pod has no fixed folders. The contacts of a user are not always at `/contacts/`: they are where the first app
put them. The type index solves this. It is a document that says for each kind of data where it is.

!!! info "You do not call it"
    `contacts`, `tickets` and `sharing` use the type index for you, with each read and each write. The code is
    in the module `resources`, and it is not a public API. This page tells what it does, because this is how
    your app finds the data of other Solid apps.

## Why it is important for you

- **Your app finds data of other apps.** The contacts of SolidOS are in your app too, because both apps look
  into the type index.
- **You never write a path of a pod into your code.** A path that is correct on one pod is wrong on the next
  one.
- **Old pods work.** The library uses a collection where it is, and moves nothing.
- **You decide if other people can find the data.** This is the only decision that you make.

## What you decide

Each function that makes a collection has the parameter `isPrivate`:

```kotlin
contacts.books.create(webId, title = "Conference contacts", isPrivate = true)
```

| `isPrivate` | Registered in | Who can discover it |
|---|---|---|
| `true` (default) | the private type index | only the user |
| `false` | the public type index | anyone who reads their profile |

!!! warning "A public entry tells something about the user"
    It gives no access to the data, because the data has its own access rules. But each person can see that the
    data **is there**, and "this person has an address book here" is already information. Use the private
    index, unless the user wants a public entry.

## How it flows

Each function of a data module starts like this:

```mermaid
sequenceDiagram
    autonumber
    participant Lib as Library
    participant Pod as Solid pod

    Lib->>Pod: GET the WebID profile
    Pod-->>Lib: solid:privateTypeIndex / solid:publicTypeIndex
    alt the profile names an index
        Lib->>Pod: GET that index
        Pod-->>Lib: registrations for vcard:AddressBook
        Note over Lib: go to the registered address,<br/>wherever it is
    else no index, and the app reads
        Note over Lib: the list is empty
    else no index, and the app writes
        Lib->>Pod: PUT a new index
        Lib->>Pod: PATCH the profile: add the link
    end
```

A pod without an index is normal: the first write makes one. A read never writes anything to the pod.

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| The list is empty, but the pod has data | no app registered the data, or the user cannot read the index | the app that wrote the data must register it |
| Another Solid app does not see the data of your app | the other app looks at a fixed path, and not into the index | nothing: the other app does not follow the specification |
| An address book opens from an old path | the index has this path, and the library goes there | nothing: this is correct |
| Other people can see that the user has a collection | your app made it with `isPrivate = false` | make a new one with `isPrivate = true` |

## Under the hood

A Solid pod has no schema and no reserved paths. If two apps guess where the tickets are, each app makes its own
copy of the same data. The type index prevents this. It connects a class of RDF, for example `vcard:AddressBook` or
`schema:Ticket`, with the address of the data.

The library thus follows a **registration**, and never a path. It also finds tickets that are at an unusual place, or
that another app registered.

All the code is in the object `TypeIndexResolver`, in the module `resources`. The classes for the document are in
`core`, in the package `core.typeindex`. The [data modules](../project/adding-a-data-module.md) use it most: when a
module makes a collection, the last step is a registration.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

A pod has two indexes, for different readers:

| Index | Types of the document | Link in the profile | Who can read it |
|---|---|---|---|
| Private | `solid:TypeIndex`, `solid:UnlistedDocument` | `solid:privateTypeIndex` | the owner |
| Public | `solid:TypeIndex`, `solid:ListedDocument` | `solid:publicTypeIndex` | everybody |

The subject of the links is the WebID. The library writes them into the document that `foaf:isPrimaryTopicOf` names,
or into the WebID document:

```turtle
@prefix solid: <http://www.w3.org/ns/solid/terms#> .

# https://alice.pod/profile/card
<https://alice.pod/profile/card#me>
    solid:privateTypeIndex <https://alice.pod/settings/privateTypeIndex> ;
    solid:publicTypeIndex  <https://alice.pod/settings/publicTypeIndex> .
```

An index is a list of `solid:TypeRegistration` nodes. The library gives each new one the address `{indexUri}#{uuid}`.
There are two kinds:

```turtle
@prefix solid: <http://www.w3.org/ns/solid/terms#> .

<> a solid:TypeIndex, solid:UnlistedDocument .

<#b3f1c0a2-5e77-4a9e-9c0d-2f6d8e4a1b90>
    a solid:TypeRegistration ;
    solid:forClass <https://schema.org/Ticket> ;
    solid:instance <https://alice.pod/datamodule/tickets/index> .

<#4e0a7d19-8c2b-4f6e-b5a3-9d1c6f2e8a47>
    a solid:TypeRegistration ;
    solid:forClass <https://solidshare.app/ns#Share> ;
    solid:instanceContainer <https://alice.pod/solidshare/shares/> .
```

- `solid:instance` names one resource. The address books and the ticket collections use it, with the address of their
  list.
- `solid:instanceContainer` names a container. Each resource in it is an instance. The list of the shares uses it.

The library writes a new index as `application/ld+json`. The Turtle above is the same graph.

#### The place of a new index

The library makes a new index at `{storage}settings/privateTypeIndex` or `{storage}settings/publicTypeIndex`. This is
only a default for a pod without an index. The profile has priority: if it names `…/settings/privateTypeIndex.ttl` or a
different place, the library goes there.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

`TypeIndexResolver` has the annotation `@InternalSolidApi`, and this is a decision. Apps use the stores for contacts,
tickets and shares, and the index is a tool below them. One object has all rules for a registration, thus no module can
forget one of them.

#### `TypeIndexResolver`: the functions

| Function | What it does |
|---|---|
| `getPrivateTypeIndex(rm, webId)` | Reads the private index. It makes one when there is none. |
| `getPublicTypeIndex(rm, webId)` | The same for the public index. |
| `instancesOf(rm, webId, forClass, isPrivate)` | Gives the registered addresses for a class. It only reads. |
| `addInstance(rm, webId, forClass, instanceUri, isPrivate)` | Registers a resource. It does nothing when the index has this address. |
| `addInstanceContainer(rm, webId, forClass, containerUri, isPrivate)` | The same for a container. |
| `removeResource(rm, webId, resourceUri)` | Removes an address from the private index, or else from the public one. |

These parts of the library call them:

- `EntityCollection` and `readableInstances` in the module `datamodule`, for all data modules
- the address books in `contacts`
- the list of the shares in `sharing`

#### `SettingTypeIndex`: the document

`SettingTypeIndex` is the public base class of `PrivateTypeIndex` and `PublicTypeIndex`. The two differ only in the types of
a new document. A document that has types keeps them.

| Member | What it does |
|---|---|
| `getInstances(forClass)`, `getInstanceContainers(forClass)` | Give all registered addresses for a class. One registration can have more than one address. |
| `addInstance`, `addInstanceContainer` | Add a registration. |
| `containsResource(uri)` | Tells if a registration has this address, for any class. |
| `removeResource(uri)` | Removes the address. A registration without an address goes away completely. |

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### Finding the index

The library looks for the link in these documents, and the first link counts:

1. The WebID document.
2. The first document that the profile names with `foaf:isPrimaryTopicOf`.
3. For the private index: the preferences file, which the profile names with `pim:preferencesFile`. The specification wants
   the link there, and SolidOS writes it there.

One link is an exception. Versions up to 0.8.1 wrote `…//settings/privateTypeIndex` when the address of the storage ended
with a slash. Some servers refuse each request to such an address. The library thus sends a `HEAD` to a link with two slashes
in its path. When the server answers that this document is not there or is closed, the library replaces the link.

#### Making an index

A function that writes makes a missing index:

1. It finds the storage of the user: the first `pim:storage` in the profile or in a linked document. When there is none, it
   takes the storage that holds the profile.
2. It makes the container `settings/`.
3. It makes the empty index. When another app was faster, the server answers `409`, and the library uses that index.
4. It adds the link to the profile with a patch of one triple. A `PUT` of the complete profile could remove the change of
   another app.

The link comes last. If the connection stops before, the profile has no link to a missing document.

#### Changing an index

Each change uses `casUpdate`:

1. It reads the index.
2. It changes the document in the memory.
3. It writes the document with `If-Match`. If the server gives no ETag, it uses `If-Unmodified-Since`.
4. After a `412`, it starts again, with four attempts at most.

Thus two apps can register at the same time, and no registration gets lost.

A registration that is already there causes no write. `removeResource` looks into the private index first, and then into the
public one. It never makes a missing index.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **Without a storage, nothing is written.** When the library finds no storage, the function fails, and the message names the
  WebID. The library does not guess a place.
- **A pod that does not answer never leads to a new index.** The library makes one only when it knows that there is no link.
  A `401` or a `5xx` for the profile or for the own preferences file stops the function.
- **A link to a missing document stays.** The functions that write then fail with `NotFound`. A new index would not have the
  registrations of the other apps. The only exception is the link with two slashes.
- **For a list, an index that is missing or closed is empty.** `readableInstances` in `datamodule` does this. It gives each
  other error to the caller.
- **The functions throw.** `TypeIndexResolver` has no `SolidResult`. The data modules make one from the exception, with
  `solidCatching`.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **A new data module does not call the resolver.** It names its class in `CollectionSpec.registeredTypeIri`, and the engine
  does the rest. See [Data modules](../project/adding-a-data-module.md#adding-a-module).
- **A public collection is one parameter.** Give `isPrivate = false`.
- **A different place for the index needs no code.** Write the link into the profile, and the library follows it.
- **Your app can read an index.** `PrivateTypeIndex` and `PublicTypeIndex` are public classes in `core`. Read the document
  with a `SolidResourceManager`.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

- `SettingTypeIndexTest`: the document, and registrations with more than one address.
- `TypeIndexResolverTest`: two apps that register at the same time, the new index and its link, the preferences file, and the
  link with two slashes.
- `EntityCollectionTest`: the way of a data module from the profile to its list, with `InMemoryPodResourceManager`.
- `SolidServerTest`: the same with a real server. See [Contributing](../project/contributing.md#against-a-real-server).

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [Solid type index](https://github.com/solid/type-indexes): `solid:TypeRegistration`, `solid:forClass`, `solid:instance`,
  `solid:instanceContainer`, and the two kinds of documents. The specification wants the link of the private index in the
  preferences file. The library reads it there, but it writes a new link into the profile. SolidOS also reads the profile
  first, and other apps read only the profile.
- [Solid WebID Profile](https://solid.github.io/webid-profile/): the profile, its extended documents, and the preferences
  file.
- [Solid Protocol](https://solidproject.org/TR/protocol): the N3 patch for the link, and the conditional requests.

</details>
