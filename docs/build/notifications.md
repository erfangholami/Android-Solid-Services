---
title: Notifications
description: The inbox of a pod - offers, requests and answers from other people - and the live changes of a resource.
tags:
  - notifications
  - ldn
  - inbox
---

# Notifications

A pod can have an inbox. Your app reads there what other people sent: offers of access, changes, requests
and answers. With the same module, it sends such messages to the pod of another person.

There are two interfaces, in two modules:

| You want | Interface | Module |
|---|---|---|
| messages about shares, with types for them | `NotificationsManager` | `sharing`, or `client` through Solid Share |
| messages of your own, or the live changes of a resource | `NotificationTransport` | `notifications` |

!!! info "The app asks for new messages"
    A pod sends nothing to a phone that sleeps. Read the inbox from time to time with a background worker, and
    when the user opens the screen. A [live subscription](#follow-a-resource-live) works only while your app
    is open.

## What you can build

- A mark for new shares that is the same on all devices of the user.
- Requests: ask another person for access, and get the answer in your app.
- A list of who gave or took back which access, and when.
- A list that changes on the screen when another device changes the pod.

## Setup

!!! info "Needs a whole-pod grant"
    Through Solid Share, these calls need a grant for the **complete pod**, because the inbox belongs to the
    account: View to read it, Edit to delete a message, and **Full access** to send a message in the name of
    the user. See [App access](app-access.md).

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.client.Solid

    val notifications = Solid.getNotificationsClient(context)
    ```

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
        implementation("com.erfangholami.solidservices:sharing")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.sharing.notifications.NotificationsManager

    val notifications = NotificationsManager.getInstance(authenticator)
    ```

## Recipes

### Make sure the user has an inbox

Without an inbox, nobody can send a message to the user. You can call this each time after the sign-in: when
there is an inbox, it changes nothing.

```kotlin
val inbox = notifications.ensureInbox(webId)
```

It makes the container, **and** it writes the address of the container into the WebID profile. Other apps look
there for the inbox.

### Read the inbox

```kotlin
val messages = notifications.listNotifications(webId)

messages.forEach { m ->
    println("${m.type} — ${m.resourceName ?: m.resourceUri} from ${m.ownerWebId}")
}
```

Each message has the resource, the access mode and the sender. When the sender gave them, it also has a
`resourceType` and a `resourceName`. Thus you can show "Alice shared a **contact**", and not only an address.

### Read incoming access requests

```kotlin
val requests = notifications.listRequests(webId)
```

Answer them through the sharing client, which creates the share and notifies the requester in one
step:

```kotlin
sharing.acceptShareRequest(webId, requests.first())
sharing.rejectShareRequest(webId, requests.first(), reason = "not this one")
```

### Ask someone for access

```kotlin
notifications.sendRequest(
    requesterWebId = webId,
    ownerWebId = "https://alice.example/profile/card#me",
    resourceUri = uri,
    requestedMode = ShareMode.READ,
    summary = "For the trip planning",
)
```

### Poll on a schedule

```kotlin
class InboxWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val messages = Solid.getNotificationsClient(applicationContext)
            .listNotifications(inputData.getString("webId")!!)
        if (messages.isNotEmpty()) postSystemNotification(messages)
        return Result.success()
    }
}
```

Start it one time, for example when the user turns the notifications on:

```kotlin
val work = PeriodicWorkRequestBuilder<InboxWorker>(15, TimeUnit.MINUTES)
    .setInputData(workDataOf("webId" to webId))
    .build()

WorkManager.getInstance(context)
    .enqueueUniquePeriodicWork("inbox", ExistingPeriodicWorkPolicy.KEEP, work)
```

This uses the WorkManager of Android (`androidx.work:work-runtime-ktx`). Android does not start periodic work more
often than each 15 minutes. Thus also read the inbox when the user opens the screen.

### Keep the inbox from growing forever

```kotlin
notifications.compactInbox(webId)                                  // drop offer/undo pairs
notifications.compactInbox(webId, olderThanIso = "2026-01-01T00:00:00Z")
notifications.deleteNotification(webId, message.notificationUri)   // one message
```

When a person takes a share back, the inbox has an offer and an `Undo` for it. `compactInbox` removes both.

### Follow a resource live

`NotificationTransport` opens a WebSocket to the pod, and tells you each change of a resource or of a container.
It is in the module `notifications`, and it works only direct to the pod:

```kotlin title="build.gradle.kts"
implementation("com.erfangholami.solidservices:notifications")
```

```{ .kotlin .annotate }
import com.erfangholami.solidservices.notifications.NotificationTransport

val transport = NotificationTransport.getInstance(authenticator)

lifecycleScope.launch {
    repeatOnLifecycle(Lifecycle.State.STARTED) {   // (1)!
        transport.subscribe(webId, containerUri)
            .onSuccess { changes -> changes.collect { reload() } }
            .onFailure { showWithoutLiveChanges() }   // (2)!
    }
}
```

1. The connection stays open only while your code collects the `Flow`. Collect it only while the screen is
   visible: Android stops connections of an app in the background.
2. Not all pod servers have WebSockets. The call then gives a failure.

### Send a message of your own

The same interface sends and reads messages of each type, for example a comment or a chat message:

```kotlin
val inbox = transport.discoverInbox(theirWebId).getOrThrow() ?: return
transport.post(webId, inbox, "text/turtle", turtle.encodeToByteArray())

val messages: List<RawNotification> = transport.list(webId, myInbox).getOrThrow()
val chat = messages.filter { MY_TYPE in it.types }
```

!!! warning "Check the sender"
    Each person can write into an inbox, and can write each name into a message. `NotificationsManager` checks
    the sender for you. `NotificationTransport` does not: your app must do it.

## How it flows

```mermaid
sequenceDiagram
    autonumber
    participant Alice as Alice's app
    participant APod as Alice's pod
    participant BPod as Bob's pod
    participant Bob as Bob's app

    Alice->>APod: createShare(uri, READ, bob)
    APod-->>Alice: ACL written
    Alice->>BPod: GET bob's profile — ldp:inbox?
    BPod-->>Alice: inbox URI
    Alice->>BPod: POST Offer (Activity Streams 2.0, DPoP-signed)
    BPod-->>Alice: 201 Created

    Note over Bob: later — polling, not push
    Bob->>BPod: GET inbox
    BPod-->>Bob: the Offer
    Note over Bob: sender is verified against<br/>the resource's actual owner
    Bob->>Bob: render "Alice shared a file"
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `NoInbox` | the receiver has no inbox | you cannot send a message to this person. The share is there nevertheless. |
| `InboxUnauthorized`, `InboxForbidden` | the inbox refused the message | the same |
| `NotificationDelivery` | the message did not arrive | send only the message again. The share is there. |
| `ImpersonationDetected` | the sender of a message is not the owner of the resource | ignore the message |
| `subscribe` gives a failure | the pod server has no WebSocket service, or the user is not signed in | show the data without live changes |
| No new message arrives | the app does not read the inbox | add a periodic worker |
| The same offer is there again and again | nobody deleted it | `compactInbox`, or `deleteNotification` after the user saw it |

Direct to the pod, these are types of `SolidError`. Through Solid Share, the exceptions have the same names with
the ending `Exception`.

## Under the hood

The notifications layer is how one account's sharing decisions reach another account's
attention: an offer of access, a changed access level, a revocation, a request for access and
its answer. It is two layers, deliberately. `NotificationTransport` is pure Linked Data
Notifications — discover an inbox, POST an opaque activity into it, list and read and delete
what is there, subscribe to a live channel — with no opinion about what any notification means.
`NotificationsManager` is SolidShare's sharing semantics on top: typed Activity Streams 2.0
activities, an anti-impersonation gate on everything read, and inbox provisioning. The sharing
layer is pull-only by decision: share notifications are infrequent enough that a periodic pull
costs less battery than a persistent push connection, so callers refresh on demand or on a
WorkManager schedule, and the transport's WebSocket channel exists for foreground live updates,
not as a replacement.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>


One LDN inbox per account, a plain LDP container whose members are the notifications:

```
{podRoot}
└── inbox/                            ← public acl:Append only; owner-read
    ├── solidshare-offer-{uuid}       ← as:Offer
    ├── solidshare-update-{uuid}      ← as:Update
    ├── solidshare-undo-{uuid}        ← as:Undo
    ├── solidshare-request-{uuid}     ← interop:AccessRequest
    ├── solidshare-accept-{uuid}      ← as:Accept (sent by an owner to a requester)
    └── solidshare-decision-accept-{uuid}  ← self-addressed as:Accept memo
```

The names are server-allocated from a `Slug` hint;
the prefixes come from the active profile's `NotificationSlugs`. The inbox is advertised with an
`ldp:inbox` triple on the WebID — or, when the WebID document is not writable (Inrupt manages
its own), on the first writable extended profile document.

An `as:Offer` is one activity document. For a typed entity share, `InboxNotifier` appends a
description of the `as:object` — its RDF class and human title — so the receiver can render
"shared a ticket" without dereferencing a resource it may not be able to read yet. The graph,
with the values `TypedShareNotificationTest` pins:

```turtle
@prefix as:     <https://www.w3.org/ns/activitystreams#> .
@prefix rdf:    <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix xsd:    <http://www.w3.org/2001/XMLSchema#> .
@prefix acl:    <http://www.w3.org/ns/auth/acl#> .
@prefix schema: <https://schema.org/> .

<#offer>
    rdf:type      as:Offer ;
    as:actor      <https://alice.pod/profile/card#me> ;
    as:object     <https://alice.pod/tickets/u1/> ;
    as:target     <https://bob.pod/profile/card#me> ;
    acl:mode      acl:Read ;
    as:published  "2026-08-02T09:14:07Z"^^xsd:dateTime .

<https://alice.pod/tickets/u1/>
    rdf:type      schema:Ticket ;
    schema:name   "Coldplay — Music of the Spheres" .
```

(The wire bytes are more verbose than this rendering: the builder declares only the `as:`,
`rdf:` and `xsd:` prefixes and then writes every term except `rdf:type` and the datatype as an
absolute IRI in angle brackets — see `buildOfferTurtle` and `objectDescriptionTurtle` in `InboxNotifier`. The
graph is identical.)

An `as:Update` is the same envelope with subject `<#update>` and type `as:Update`, carrying the *new* mode; it exists as a distinct verb so the receiver
sees "your access changed" rather than a fresh share. It takes the same optional object
description. An `as:Undo` retracts access:

```turtle
<#undo>
    rdf:type      as:Undo ;
    as:actor      <https://alice.pod/profile/card#me> ;
    as:object     <https://alice.pod/tickets/u1/> ;
    as:target     <https://bob.pod/profile/card#me> ;
    as:published  "2026-08-02T09:20:00Z"^^xsd:dateTime .
```

This deviates from strict AS2 on purpose: `as:object` names the resource whose access was
withdrawn, not the URI of the prior Offer activity, because the receiver keys its
received-shares index by `(owner, resource)` and the prior Offer may already have been deleted
from its inbox. `sendUndo` never writes `acl:mode`. The request/accept/reject family uses the
same envelope — `interop:AccessRequest` (SAI) as the type for requests, `as:inReplyTo` linking
an Accept back to the request it answers, `as:summary` carrying a rejection rationale. The
`decision-*` items are the owner's own Accept/Reject mirrored into their *own* inbox as a
read-only memo of the decision; the reader tells them apart from a genuine incoming
accept/reject purely by the actor being the inbox owner.

The `acl:mode` triple on the activity is a WAC term inside an AS2 activity — an extension, not
vocabulary invention. New notifications always carry it; a legacy `solidshare:mode` string
literal is still accepted on read (`ShareNotificationRDF.mode`).

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>


#### `NotificationsManager` — the sharing semantics

In the module `sharing`, obtained via `getInstance(authenticator | resourceManager, profile)`. Every verb
returns `SolidResult`.

| Verb | What it does |
|---|---|
| `listNotifications(webId)` | Every recognised activity in the inbox as typed `ShareNotification`s, ownership-gated. |
| `listRequests(webId)` | Every `interop:AccessRequest` for a resource the reader owns, as `ShareRequest`s. |
| `deleteNotification(webId, uri)` | Removes one inbox item — dismissal; the ACLs and share indexes stay the truth. |
| `compactInbox(webId, olderThanIso?)` | Deletes cancelled Offer/Undo pairs and items older than the cutoff; returns the count. |
| `ensureInbox(webId)` | Discovers or creates an append-enabled inbox and returns its URI; idempotent. |
| `sendOffer(owner, receiver, resource, mode, type?, name?)` | Posts an `as:Offer`; the optional pair announces a typed entity share. |
| `sendUpdate(…)` | Posts an `as:Update` with the new mode; same typed-object option. |
| `sendUndo(owner, receiver, resource)` | Posts an `as:Undo`. |
| `sendRequest(requester, owner, resource, mode, summary?)` | Posts an `interop:AccessRequest` to the owner. |
| `sendAccept(owner, requester, resource, mode, requestUri?)` | Posts an `as:Accept`, linked back via `as:inReplyTo`. |
| `sendReject(owner, requester, resource, reason?)` | Posts an `as:Reject` with the rationale in `as:summary`. |
| `recordDecisionGranted / recordDecisionRejected` | The same Accept/Reject posted into the owner's **own** inbox as a memo. |

The sends are used internally by `SharingManager.createShare`, `updateShare` and `revokeShare`,
which treat them as best-effort: the WAC/ACP grant is the access relationship, the notification
is the courtesy, and a share succeeds even when its notification cannot be delivered.

`ShareNotification`
carries the notification URI, the `ShareNotificationType`, actor, resource, mode, summary,
published timestamp, the target WebID (meaningful for decision memos), and — for typed entity
shares — `resourceType` and `resourceName` read off the object description.

#### `NotificationTransport` — the protocol layer

It has a module of its own, `notifications`, and it is public precisely so other domains — a chat message, a comment, a follow request — can ride
the same machinery without inheriting sharing semantics.

| Verb | What it does |
|---|---|
| `discoverInbox(webId)` | The advertised inbox URI, or null. |
| `post(webId, inbox, contentType, body, slug?)` | POSTs an opaque body; returns the created `Location`. |
| `list(webId, inbox)` | Every item decoded to a generic `RawNotification`; unparseable items are skipped, never fatal. |
| `read(webId, notificationUri)` | One item, decoded. |
| `delete(webId, notificationUri)` | `true` when the server confirmed. |
| `subscribe(webId, resourceUri)` | A cold `Flow<RawNotification>` over a `WebSocketChannel2023` channel. |

`RawNotification` is the AS2 envelope — subject, types, actor,
object, target, summary, published, inReplyTo — plus every raw quad, with `objectsOf(predicate)`
as the escape hatch for predicates the envelope does not model, which
is exactly how a domain layer reads something like `acl:mode` without the transport knowing WAC
exists.

`subscribe` lives only while collected — cancelling the collection closes the socket. On
Android that means collecting under a lifecycle scope while a screen is visible; a persistent
socket does not survive Doze, which is why it complements rather than replaces inbox polling.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>


#### Sending an Offer

1. `sendOffer` encodes the resource IRI and hands off to `InboxNotifier.postOffer`.
2. `InboxDiscovery.resolveInboxOf(receiver, sender)` finds the
   receiver's inbox by following advertisements, never guessing a path: an anonymous read of the
   receiver's profile for `ldp:inbox`, then an anonymous `HEAD` for a `Link: rel="…ldp#inbox"`
   header, then each extended profile document (`rdfs:seeAlso` / `foaf:isPrimaryTopicOf`) read
   anonymously and, failing that, with the sender's session.
3. The body is built — envelope plus, for a typed share, the object description — and POSTed as
   Turtle (`text/turtle`) with `Slug: solidshare-offer-{uuid}`.
4. The outcome collapses into `InboxPostResult` — success with the
   `Location`, or `NoInbox` / `Unauthorized` / `Forbidden` / `HttpError` / `NetworkError` — which
   the manager maps onto variants of `SolidError`.

#### Reading the inbox

`InboxReader.listNotifications` resolves the reader's own inbox
(`InboxDiscovery.resolveOwnInbox`, authenticated this time), lists the container, and parses
each member as a `ShareNotificationRDF`.
Only `as:Offer`, `as:Update`, `as:Accept`, `as:Undo` and `as:Reject` are recognised; anything
else — including other apps' LDN traffic — parses to a null type and is skipped, and each item
is wrapped in its own `runCatching` so one malformed notification never fails the listing.
Parsing needs no network: the Activity Streams 2.0 `@context` every notification names is a part of
`rdf-jsonld`, and any other remote context is fetched once and kept in an in-memory cache, so an
inbox read does not depend on `www.w3.org` answering. An
Accept or Reject whose actor is the inbox owner becomes `DECISION_GRANTED` /
`DECISION_REJECTED`. The mode is the strongest of the `acl:mode` IRIs,
falling back to the profile's legacy literal. Typed entity shares surface through
`ShareNotificationRDF.objectType()` and `objectName()`, which read `rdf:type` and `schema:name` off the `as:object`
node rather than the activity node.

Listing is a pure read: it does not delete inbox items (the inbox is the durable history —
`deleteNotification` is the explicit dismissal) and it does not itself rewrite the
received-shares index. The mirror is the caller's second step:
`SharingManager.syncReceivedShares(webId, notifications)`
takes the already-gated batch, collapses it to the newest presence-changing event per
`(owner, resource)` — grant beats revoke on a timestamp tie
— then applies OFFER/ACCEPTED/UPDATED as add-or-update
and UNDO as removal, so one inbox read feeds both the
notifications feed and the "shared with me" view.

#### The anti-impersonation gate

An LDN inbox is world-appendable by design, so "the actor says they shared this" proves
nothing: anyone can POST an Offer naming any actor and any resource. Before a notification is
surfaced, `InboxReader.actorMatchesOwner` demands evidence that the
claimed actor actually controls the resource:

1. **`solid:owner` first.** A `HEAD` of the resource as the reader; if the server sends a
   `Link: rel="solid:owner"` header (`SolidMetadata.ownerUri`), that WebID must equal the
   claimed actor — decisive in both directions, kept or dropped.
2. **Declared storage otherwise.** The claimed actor's WebID profile is read and the resource
   must sit under one of its `pim:storage` roots: the canonical resource
   IRI starts with the storage root, the resource host equals the storage host, and the storage
   host is **same-site** with the WebID host — same registrable suffix, not same host. Same-site is what admits the legitimate multi-domain split
   (`id.provider.example` identity, `storage.provider.example` storage) while the storage-prefix
   check still stops a tenant on a shared host from forging offers about a neighbour's data.

The foreign actor's profile is fetched with `readPublic` first and the authenticated session
only as a fallback, and that order is load-bearing: some identity hosts
— Inrupt's `id.inrupt.com` among them — refuse an authenticated read of a foreign WebID profile
with a 401 while serving the same document anonymously, so authenticating first silently
dropped every notification from those actors.

Two kinds skip the gate: the reader's own decision memos, and an
incoming `as:Reject` — a rejection confers no access, so forging one gains nothing, and the
reader frequently cannot probe a resource it has just been denied.

`listRequests` gates differently: an `interop:AccessRequest` is only surfaced when the
requested resource belongs to the *reader* — under the reader's own declared storage, or on the
reader's WebID host. A request about somebody else's resource is noise.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>


- **No inbox discoverable on send** — `InboxPostResult.NoInbox` becomes
  `SolidError.NoInbox` ("No inbox advertised for …").
  `SharingManager` ignores it: the grant already stands, and the receiver can still discover the
  share by probing access. The notifier never provisions somebody else's inbox — `ensureInbox`
  is strictly for one's own account.
- **Append-only is the working state, not a failure.** Senders POST blind and never read the
  target inbox. On the reader's side, a 401/403 reading one's *own* inbox is loud —
  `SolidError.InboxUnauthorized` / `InboxForbidden` — because that
  is a misconfiguration, not a policy; any other read error lists as empty. `ensureInbox`
  re-asserts public `acl:Append` on every call, so
  an inbox created before the grant existed, or by another client, is repaired. The grant is
  write-only on both backends — `includeImpliedModes = false` skips
  the sharing UI's implied `acl:Read`, since WAC's `acl:Append` suffices to create a member and
  LDN gates writing, not reading.
- **An actor whose profile will not resolve** fails closed. When neither the anonymous nor the
  authenticated profile read succeeds and no `solid:owner` header vouches for the resource, the
  storage check cannot run and the notification is dropped and logged. Unverifiable is treated as forged.
- **Multi-domain pods once broke the gate.** The earlier check required the resource host to
  equal the WebID host, which dropped every legitimate notification from ESS-style deployments
  that split identity and storage across sibling subdomains. The fix is the current two-step
  gate — `solid:owner` first, then declared-`pim:storage` matching with the same-site rather
  than same-host comparison — and `InboxReaderGateTest` pins the ESS-style split as kept.
- **`compactInbox` deletes best-effort**: a
  cancelled Offer/Undo pair for the same `(actor, resource)` deletes both sides, an age cutoff
  removes stale items, per-item delete failures are logged and skipped, unrecognised foreign
  notifications are left alone, and an item without `as:published` is never deleted by age —
  only by pair-cancellation.
- **`subscribe` fails early and typed**: without an authenticated session, or when the pod's
  storage description advertises no `WebSocketChannel2023` service, it returns a failure rather
  than a dead Flow. Channel negotiation retries a
  401 once with a forced token refresh, honours DPoP nonces, and gives up after three attempts; undecodable frames are dropped, and socket failure
  closes the Flow with the cause.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>


- **`ShareNotificationProfile`**
  — the only two SolidShare-specific conventions in the layer, made pluggable: the legacy
  mode-literal vocabulary accepted on read, and the `Slug` prefixes written on send. The wire
  shape itself is standards-based (AS2 + WAC `acl:mode` + SAI `interop:AccessRequest`), so
  passing a different profile to `getInstance` rebrands the flow without forking it.
- **`NotificationTransport` as a foundation** — post and read your own activity kinds in your
  own domain layer; `RawNotification.objectsOf` reaches any predicate the AS2 envelope does not
  model, which is the same seam the sharing layer uses for `acl:mode`.
- **Typed object descriptions** — `resourceType` / `resourceName` on `sendOffer` and
  `sendUpdate` are how data modules announce "this is a ticket named X"; a new module passes its
  own class IRI and display name and the reader surfaces both without changes.
- **Live channels** — `subscribe` is the seam for foreground reactivity. Only
  `WebSocketChannel2023` is implemented; the other channel types are named in the vocabulary `Notify` but
  deliberately not built: webhooks need a public endpoint a phone does not have, and for a
  foreground-only complement to polling one channel type suffices.
- **Background push is deliberately absent.** The sharing layer polls (the KDoc on
  `NotificationsManager` states the reasoning): sharing notifications are rare, Android's
  effective periodic-work floor is 15 minutes, and a persistent connection buys latency nobody
  asked for at a battery cost everybody pays.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>


The tests of the sharing semantics are in the module `sharing`, and the tests of the protocol layer are in
`notifications`. Both use a `FakeSolidResourceManager` with injectable `onRead` / `onReadPublic` / `onHead`
lambdas.

`InboxReaderGateTest` pins the gate's decisions: a forged offer for another tenant's
resource on a shared host is dropped; an offer under the actor's own declared storage is kept;
a `solid:owner` header naming the actor keeps a notification that would otherwise fail the
storage check, and one naming somebody else drops it; and the ESS-style identity/storage split
across sibling subdomains is kept. `TypedShareNotificationTest` pins both halves of typed
shares — the notifier writes the object description with `rdf:type` and `schema:name`, an
untyped offer writes none, and the reader surfaces `resourceType` / `resourceName` on the
parsed notification. `InboxReaderRequestsTest` pins the requests gate: own-resource requests
surface, foreign-resource requests drop, untyped items are ignored.

`NotificationTransportTest` pins the protocol layer: the created `Location` on success, HTTP
error propagation, delete delegation, inbox discovery via a HEAD link and the null result when
nothing is advertised, a listing that surfaces read errors without throwing, and both
`subscribe` refusals. `WebSocketChannel2023ClientTest.kt` pins channel negotiation
(`notify:receiveFrom` extraction) and that pushed frames decode into `RawNotification`s.
`RawNotificationParserTest` and `RawNotificationTest` pin the envelope: AS2 field
extraction, `as:inReplyTo`, empty documents, preferring an AS2-typed subject over a blank node,
and `objectsOf` scoping to the activity subject. `JsonLdFormatTest` in `rdf-jsonld` pins that the
bundled Activity Streams context needs no network. `SolidShareNotificationProfileTest` pins
that the default profile reproduces SolidShare's literals and slugs exactly and that a custom
profile rebrands them.

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>


- [Solid Notifications Protocol](https://solidproject.org/TR/notifications-protocol) — the
  subscription model behind `subscribe`; only the resource-change channel is used, not push
  delivery of sharing notifications, which is the pull-only decision above.
- [Linked Data Notifications](https://www.w3.org/TR/ldn/) — the inbox itself: sender (POST to
  a discovered `ldp:inbox`) and consumer (list the container, read the members) are
  implemented against any conformant receiver. One lean on a SHOULD: notifications are posted
  as Turtle, which LDN receivers should accept alongside the mandatory JSON-LD, and every
  Solid server is an RDF store anyway.
- [Activity Streams 2.0 Core](https://www.w3.org/TR/activitystreams-core/) and
  [Vocabulary](https://www.w3.org/TR/activitystreams-vocabulary/) — the activity envelope and
  the Offer/Update/Accept/Undo/Reject types. Two
  deliberate deviations: `as:Undo` targets the resource rather than the prior activity, and
  WAC `acl:mode` rides on the activity as an extension predicate.
- [WebSocketChannel2023](https://solid.github.io/notifications/websocket-channel-2023) — the
  one channel type implemented. `EventSourceChannel2023`, `WebhookChannel2023`,
  `StreamingHTTPChannel2023` and `LDNChannel2023` are named in the vocabulary and not
  implemented — a decision, for the reasons under extension points.
- [Web Access Control](https://solidproject.org/TR/wac) — the `acl:mode` IRIs inside
  notifications and the append-only inbox grant.
- [Solid Application Interoperability](https://solidproject.org/TR/sai) — the
  `interop:AccessRequest` class for the request-to-share flow; the registries themselves are
  the sharing feature's concern, not this layer's.


</details>