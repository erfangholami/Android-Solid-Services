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

Each read of a data module starts like this:

```mermaid
sequenceDiagram
    autonumber
    participant Lib as Library
    participant Pod as Solid pod

    Lib->>Pod: GET the WebID profile
    Pod-->>Lib: solid:privateTypeIndex / solid:publicTypeIndex
    alt an index is advertised
        Lib->>Pod: GET that index
        Pod-->>Lib: registrations for vcard:AddressBook
        Note over Lib: follow the registration —<br/>wherever it points
    else nothing advertised
        Note over Lib: bootstrap one, register it,<br/>and link it from the profile
    end
```

A pod without an index is normal: the first write makes one. When the library cannot read the index, a list is
**empty**, and the call does not fail.

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| Empty lists on a pod that has data | the data was never registered, or the index is unreadable | nothing to fix in your app; the module follows registrations only |
| Data written by your app is invisible to another Solid app | that app looks at a hard-coded path instead of the index | not fixable from here — the other app is not following the spec |
| A book at an old path still resolving | discovery follows registrations, not paths | working as intended |
| Something private turned up in someone else's view | it was created with `isPrivate = false` | recreate it privately; registration is not access, but it is disclosure |

## Under the hood

A Solid pod has no schema and no reserved paths. Nothing says where address books or tickets
live, and two apps that guessed differently would each end up maintaining a private copy of the
same data. The type index is the pod's answer: a document that maps RDF classes —
`vcard:AddressBook`, `schema:Ticket` — to the resources holding their instances. Discovery
therefore follows a *registration*, never a path: the library asks the index where data of a
class is registered and goes wherever the answer points, so a pod that keeps its tickets
somewhere unusual, or registered them through another app entirely, still resolves. A URI is an
identity, not a directory convention.

Everything the library does to an index goes through one object, `TypeIndexResolver` in the module
`resources`. The document model is in `core`, in the package `core.typeindex`. The
[data modules](../project/adding-a-data-module.md) are its main customer: every collection bootstrap ends in a
registration, and every collection lookup starts from one.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>


A pod carries two indexes with different audiences:

| Index | Document types | Profile link | Audience |
|---|---|---|---|
| Private | `solid:TypeIndex`, `solid:UnlistedDocument` | `solid:privateTypeIndex` | The owner; access-controlled |
| Public | `solid:TypeIndex`, `solid:ListedDocument` | `solid:publicTypeIndex` | Anyone; advertises what the pod holds |

The links hang off the WebID subject. After a bootstrap, the profile document that
`foaf:isPrimaryTopicOf` points at carries:

```turtle
@prefix solid: <http://www.w3.org/ns/solid/terms#> .

# https://alice.pod/profile/card
<https://alice.pod/profile/card#me>
    solid:privateTypeIndex <https://alice.pod/settings/privateTypeIndex> ;
    solid:publicTypeIndex  <https://alice.pod/settings/publicTypeIndex> .
```

An index is a flat set of `solid:TypeRegistration` nodes, one per registration, each minted at
`{indexUri}#{uuid}`. Both registration forms, as the library writes
them today:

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

`solid:instance` names one resource that *is* data of the class; `solid:instanceContainer` names
a container whose members are. Both forms are live: data-module collections and contact books
register as instances pointing at their index document, the sharing bookkeeping container registers as an instance container, and collections found under the older container form are still
read and migrated in place without moving a resource — see
[data modules](../project/adding-a-data-module.md#existing-pods-are-not-relocated-and-that-is-a-decision).

Index documents are created with content type `application/ld+json`; the Turtle above is the same graph as a reader sees it.

#### `settings/` is a default, not a rule

Missing indexes are bootstrapped at `{storage}settings/privateTypeIndex` and
`{storage}settings/publicTypeIndex` — the defaults baked into the profile setters of
`WebId`. The storage address ends with one slash, whether the profile writes it or not. But
resolution always reads the profile first, so a pod whose provider provisioned
`…/settings/privateTypeIndex.ttl` — or any other location — is used exactly where its profile
says. The default applies only to a pod that advertises no index at all.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>


`TypeIndexResolver` has the annotation `@InternalSolidApi`, and that is a decision: apps talk to stores
(contacts, tickets, sharing), and the index is the discovery plumbing beneath them. One object keeps the
registration invariants — idempotence, compare-and-set — in one place instead of re-proven in every
caller. The surface below is what the library's own modules use.

#### `TypeIndexResolver` — the verbs

| Verb | What it does |
|---|---|
| `getPrivateTypeIndex(rm, webId)` | The private index document, resolved through the profile and bootstrapped if absent. |
| `getPublicTypeIndex(rm, webId)` | The same for the public index. |
| `addInstance(rm, webId, forClass, instanceUri, isPrivate)` | Registers an instance in the chosen index; a no-op when already registered. |
| `addInstanceContainer(rm, webId, forClass, containerUri, isPrivate)` | The container form of the same registration. |
| `removeResource(rm, webId, resourceUri)` | Drops the registration pointing at the resource — private index first, public only if the private one had none. |

Callers today: `PodCollections.registeredInstances` / `registeredContainers`,
`EntityCollection.ensureIndex`, the contacts engine on book
create and delete, `ContactsPodAccess`, and
`SharingManagerHelper`.

#### `SettingTypeIndex` — the document model

`SettingTypeIndex` is the public, abstract in-memory index; `PrivateTypeIndex` and `PublicTypeIndex` differ only in
the typing their `setTypes()` stamps — and they stamp it only when the document subject has no
type triples yet, so reading an existing index never rewrites how it was typed.

| Member | Behaviour |
|---|---|
| `getInstances(forClass)` / `getInstanceContainers(forClass)` | All registered URIs of that form for the class. |
| `addInstance` / `addInstanceContainer` | Mints `{index}#{uuid}` and adds the three registration triples. |
| `containsResource(uri)` | True when the URI appears as *any* object — the resource is found regardless of the class it was registered under. |
| `removeResource(uri)` | Removes the whole registration node: the `rdf:type`, `solid:forClass` and pointer triples go together. |

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>


#### Resolving an advertised index

1. The WebID document is read and its `solid:privateTypeIndex` / `solid:publicTypeIndex` link
   taken if present (`resolveTypeIndexUri`).
2. Otherwise the extended profile is read — the first `foaf:isPrimaryTopicOf` document, or the
   WebID document again when there is none — and the link taken from there.
3. A found link ends resolution. The URI is used as-is, wherever it points.

One link is an exception. Releases up to 0.8.1 wrote `…//settings/privateTypeIndex` when the storage
address ended with a slash. Some servers refuse each request to such an address. The resolver thus
sends a `HEAD` to a link with two slashes in its path, and it replaces the link when the `HEAD` fails
(`usableTypeIndex`).

Only `foaf:isPrimaryTopicOf` is followed at this step. `rdfs:seeAlso` documents are consulted
for storage discovery but not for index links.

#### Bootstrapping when no index is advertised

1. A storage root is resolved: the profile's first `pim:storage`, else
   `StorageDiscovery.discover` — which also reads the primary-topic and `seeAlso` documents,
   then walks up the URI hierarchy probing `HEAD` for a `pim:Storage` ancestor
   (`resolveStorage`).
2. The default URI is derived and set on the in-memory extended profile
   (`WebId.setPrivateTypeIndex`).
3. `ensureContainer` creates `settings/` bottom-up.
4. The empty, typed index document is created. `CONFLICT` is swallowed: another client creating
   it first is a success, and its document is what subsequent reads return (`createIfAbsent`).
5. The link is written into the extended profile document with an N3 Patch of one triple — never a
   full-document PUT, because the profile is shared real estate other apps write too. The
   link comes last. An interrupted bootstrap thus leaves no link to a missing document.

Every verb resolves this way, including the plain getters — `getPrivateTypeIndex` on a virgin
pod returns having left it with a linked, existing index.

#### Registering and removing

Every mutation runs under `casUpdate`:
read a fresh copy, apply the change in memory, write back under `If-Match` (falling back to
`If-Unmodified-Since` when the server sends no ETag), and on 412 re-read and retry with backoff,
up to four attempts. Two apps registering concurrently both land — the loser of the race retries
on top of the winner's document instead of clobbering it.

Registration is idempotent by inspection, not by convention: when the URI is already registered
the mutation returns `false` and `casUpdate` skips the write entirely,
so re-running a bootstrap costs a read, never a write.

`removeResource` tries the private index first and stops as soon as a registration was dropped
there; only then does it touch the public one. An index the profile does not advertise
is skipped rather than bootstrapped — `findTypeIndexUri` returns `null` — because
creating an index in order to remove nothing from it would be pointless work on someone else's
pod.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>


- **No storage, no bootstrap.** When neither the profile nor discovery yields a `pim:storage`,
  the resolver throws an `IllegalStateException` naming the WebID (`resolveStorage`)
  rather than allocating an index at a guessed location — the same stance as `requireStorage` in
  the data modules.
- **Registration races are retried.** A 412 inside `casUpdate` re-reads and retries; after four
  attempts the failure surfaces instead of looping forever.
- **Bootstrap create races are tolerated narrowly.** Only `CONFLICT` is treated as "someone got
  there first" (`createIfAbsent`). A server that reports the same race as `PRECONDITION_FAILED` surfaces
  it — narrower than the collection-index create, which swallows both.
- **A dangling link is not repaired**, except the double-slash link that is described above.
  Bootstrap triggers on a missing *link*, not a missing document. When the profile advertises an index
  that then 404s, every verb fails with `NOT_FOUND` rather than silently minting a replacement — a
  replacement would not carry the registrations other apps believe exist.
- **Failures are exceptions here.** Every hop calls `getOrThrow()`; the resolver has no
  `SolidResult` surface of its own. The module engines that call it re-wrap at their own result
  boundary (`solidCatching`).

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>


- **A new data module never touches the resolver.** It states its class in
  `CollectionSpec.registeredTypeIri` and inherits registration and lookup from
  the toolkit — see [data modules](../project/adding-a-data-module.md#adding-a-module).
- **Public registration is one boolean.** Both add verbs take `isPrivate`; the contacts engine
  passes it through from `createBook`, so an advertised, publicly
  discoverable address book costs a flag, not a code path.
- **A custom index location needs no hook.** Resolution reads the profile first and any existing
  link wins, so pointing `solid:privateTypeIndex` somewhere else is honored automatically.
- **Direct reads are open.** `SettingTypeIndex` and its subclasses are public in `core`, so an app with a
  `SolidResourceManager` can read an index as a `PrivateTypeIndex` and query it.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>


`TypeIndexResolverTest` pins the decisions. Its fixture, `VersionedIndexPod`, versions the index with ETags and exposes a
`beforeUpdate` hook that injects a competing registration mid-flight, so the race is real rather
than simulated. The pins: a registration racing another app's keeps both — the update carries
`If-Match`, the 412 is retried, and the other app's registration survives; re-registering an
already-registered instance writes nothing; removing an unregistered resource writes nothing;
bootstrapping tolerates another app creating the index first (409 on create still yields the
index); bootstrapping registers the profile link via exactly one PATCH targeting the profile
document, with no full-document PUT; the index exists before that PATCH; and a double-slash link is
replaced only when it leads nowhere.

The toolkit-level behaviour on top — allocate under `datamodule/`, register, reuse, migrate the
registration path — is pinned in `EntityCollectionTest` against
`InMemoryPodResourceManager`, whose `inMemoryPod(…)` seeds both type indexes; see
[data modules](../project/adding-a-data-module.md#tests).

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>


- [Solid WebID Profile](https://solid.github.io/webid-profile/) — the
  `solid:privateTypeIndex` / `solid:publicTypeIndex` links and the extended-profile documents
  they may live in. The draft also allows the private link to live in the `pim:preferencesFile`;
  the resolver reads the WebID document and its `foaf:isPrimaryTopicOf` extension only, so a
  link kept solely in the preferences file is not found and a fresh index is bootstrapped beside
  it. Named here so a reader can tell the omission from a decision: it is a decision, revisited
  if a pod in the wild turns up that keeps the link nowhere else.
- [Solid type index](https://github.com/solid/type-indexes) — `solid:TypeRegistration`,
  `solid:forClass`, the `solid:instance` / `solid:instanceContainer` forms, and the
  `solid:ListedDocument` / `solid:UnlistedDocument` split this page describes.
- [Solid Protocol](https://solidproject.org/TR/protocol) — N3 Patch, which carries the
  profile-link insert, and the conditional-request semantics `casUpdate` builds on.


</details>