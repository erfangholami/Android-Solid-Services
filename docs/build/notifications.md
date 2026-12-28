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

An empty list means that there are no messages. When the pod does not answer, the call fails.

### Read incoming access requests

```kotlin
val requests = notifications.listRequests(webId)
```

Give the answer with the sharing client. It makes the share, and it also tells the other person:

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

When a person takes a share back, the inbox has an offer and an `Undo` for it. `compactInbox` removes both. A new offer
that came after the `Undo` stays.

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
2. Not all pod servers have WebSockets. The call then gives a failure with the HTTP status `501`.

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
| `subscribe` gives a failure with the status `501` | the pod server has no WebSocket service, or the transport has no session | show the data without live changes |
| No new message arrives | the app does not read the inbox | add a periodic worker |
| The same offer is there again and again | nobody deleted it | `compactInbox`, or `deleteNotification` after the user saw it |

Direct to the pod, these are types of `SolidError`. Through Solid Share, the exceptions have the same names with
the ending `Exception`.

## Under the hood

The decision of one user must arrive at a different user. It can be an offer, a new level, the end of a share, a request, or
the answer to a request. The library sends each of them as a message to the inbox of the receiver. There are two layers:

- `NotificationTransport` knows only the protocol, Linked Data Notifications. It finds an inbox, sends a message to it, and
  reads, lists and deletes the messages. It also opens the WebSocket for live changes. It does not know what a message
  means.
- `NotificationsManager` knows the messages about shares. It writes them as Activity Streams 2.0, checks the sender of each
  message, and makes an inbox when there is none.

`NotificationsManager` does not keep a connection open. Such messages are rare, and an open connection needs power all the
time. Your app reads the inbox when the user opens the screen, and with periodic work.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

Each account has one inbox. It is a normal container, and each message is a resource in it:

```
{podRoot}
└── inbox/                            ← each person can add a message, and only the owner can read
    ├── solidshare-offer-{uuid}       ← as:Offer
    ├── solidshare-update-{uuid}      ← as:Update
    ├── solidshare-undo-{uuid}        ← as:Undo
    ├── solidshare-request-{uuid}     ← interop:AccessRequest
    ├── solidshare-accept-{uuid}      ← as:Accept
    └── solidshare-decision-accept-{uuid}  ← the own decision of the owner
```

The server gives the names. The library only suggests them, with the header `Slug`. `NotificationSlugs` has the first part of
each name.

The triple `ldp:inbox` tells other apps where the inbox is. The library first tries to write it into a document that belongs
to the profile, and then into the WebID document. Some providers do not let you change the WebID document, for example
Inrupt.

An `as:Offer` is a small document. For the share of an entity, `InboxNotifier` adds the class and the title of the entity. The
app of the receiver can then show "a ticket" before it reads the resource. `TypedShareNotificationTest` checks these triples:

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

The real text is longer. It has prefixes only for `as:`, `rdf:` and `xsd:`, and it writes most names as complete addresses.
The triples are the same.

An `as:Update` looks the same. Its subject is `<#update>`, its type is `as:Update`, and its mode is the new one. The receiver
thus sees "your access changed", and not a new share.

An `as:Undo` ends the access:

```turtle
<#undo>
    rdf:type      as:Undo ;
    as:actor      <https://alice.pod/profile/card#me> ;
    as:object     <https://alice.pod/tickets/u1/> ;
    as:target     <https://bob.pod/profile/card#me> ;
    as:published  "2026-08-02T09:20:00Z"^^xsd:dateTime .
```

Here, the library does not do exactly what Activity Streams says. `as:object` is the resource, and not the older offer. The
library finds a received share by its owner and its resource, and the offer is possibly not in the inbox any more. An `as:Undo`
has no mode.

The other messages have the same form:

- **A request** has the type `interop:AccessRequest`.
- **An `as:Accept`** names the request with `as:inReplyTo`.
- **An `as:Reject`** can have a reason in `as:summary`.
- **`decision-…`** is a copy of the own answer of the owner, in the own inbox. It only tells what the owner decided. The
  library knows it by its sender, because the sender is the owner of the inbox.

`acl:mode` is a term of Web Access Control in a message of Activity Streams. The library also reads the older form, a text in
`solidshare:mode`.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

#### `NotificationsManager`: the messages about shares

It is in the module `sharing`. `NotificationsManager.getInstance(session)` gives it to you, and a second parameter takes a
`ShareNotificationProfile`. Each function returns a `SolidResult`.

| Function | What it does |
|---|---|
| `listNotifications(webId)` | Reads each message about a share, and checks its sender. |
| `listRequests(webId)` | Reads each request for a resource of this user. |
| `deleteNotification(webId, uri)` | Deletes one message. The access and the lists of shares do not change. |
| `compactInbox(webId, olderThanIso?)` | Deletes the messages of shares that ended, and the messages before the given time. It returns how many. |
| `ensureInbox(webId)` | Finds the inbox or makes one, and returns its address. |
| `sendOffer(owner, receiver, resource, mode, type?, name?)` | Sends an `as:Offer`. The type and the name are for the share of an entity. |
| `sendUpdate(…)` | Sends an `as:Update` with the new mode. |
| `sendUndo(owner, receiver, resource)` | Sends an `as:Undo`. |
| `sendRequest(requester, owner, resource, mode, summary?)` | Asks the owner for access. |
| `sendAccept(owner, requester, resource, mode, requestUri?)` | Tells that the owner said yes. |
| `sendReject(owner, requester, resource, reason?)` | Tells that the owner said no, with a reason if there is one. |
| `recordDecisionGranted`, `recordDecisionRejected` | Write the answer into the **own** inbox of the owner. |

`SharingManager` calls the functions that send, for example in `createShare`. A share does not fail when its message does not
arrive, because only the access rule gives the access.

A `ShareNotification` has its address, its type, the sender, the resource, the mode, the summary and the time. For a decision,
`targetWebId` is the person who asked. For the share of an entity, `resourceType` and `resourceName` are there too.

#### `NotificationTransport`: the protocol

It is in the module `notifications`. Use it for messages of your own, for example a chat message or a comment.

| Function | What it does |
|---|---|
| `discoverInbox(webId)` | Returns the address of the inbox, or `null` when the person has none. |
| `post(webId, inbox, contentType, body, slug?)` | Sends a message, and returns its new address. |
| `list(webId, inbox)` | Reads each message as a `RawNotification`. It skips a message that the server refuses, or that is not RDF. |
| `read(webId, notificationUri)` | Reads one message. |
| `delete(webId, notificationUri)` | Deletes one message. |
| `subscribe(webId, resourceUri)` | Returns a `Flow` with the live changes of a resource. |

A `RawNotification` has the usual parts of Activity Streams: the types, the actor, the object, the target, the summary, the time
and `inReplyTo`. It also has all triples of the message. `objectsOf(predicate)` reads a triple that has no property of its own.
For example, `objectsOf(ACL.MODE)` gives the mode of an offer.

The socket of `subscribe` is open only while your code collects the `Flow`. Thus collect it only while a screen is visible.
Android closes the connections of an app that sleeps, thus your app must also read the inbox from time to time.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### The way of an offer

1. `sendOffer` gives the message to `InboxNotifier`.
2. `InboxDiscovery` looks for the inbox of the receiver, in this order:
    1. `ldp:inbox` in the public profile
    2. the header `Link: rel="…ldp#inbox"` of the profile
    3. `ldp:inbox` in the documents that the profile names with `rdfs:seeAlso` or `foaf:isPrimaryTopicOf`
3. When the profile names no inbox, the library tries `inbox/` in the storage of the receiver. This is the usual place. If this
   address refuses the message, the result is `NoInbox`. When the profile does not answer, the library sends nothing, and the
   result is that error.
4. The library sends the message as Turtle, with the header `Slug: solidshare-offer-{uuid}`.
5. When the server refuses the message, the result is one of the types of `SolidError`, for example `InboxForbidden`.

#### Reading the inbox

`InboxReader.listNotifications` finds the own inbox, lists it, and reads each message:

- It knows `as:Offer`, `as:Update`, `as:Accept`, `as:Undo` and `as:Reject`. It skips all other messages, for example those of
  different apps.
- One message that it cannot read does not stop the others. Only a broken connection stops the function.
- When a message has more than one mode, the strongest one counts.
- When the sender of an `as:Accept` or an `as:Reject` is the owner of the inbox, the type is `DECISION_GRANTED` or
  `DECISION_REJECTED`.
- The type and the title of an entity come from the triples of the **object**, `rdf:type` and `schema:name`.

A message can be JSON-LD with a remote context. The context of Activity Streams is a part of the module `rdf-jsonld`, thus no
request to `www.w3.org` is necessary. The library loads a different context one time, and keeps it in memory.

The functions that list messages only read. They delete no message, and they do not change the list of received shares. Your
app does this in a second step: `SharingManager.syncReceivedShares(webId, notifications)`. One read of the inbox is thus enough
for the list of messages and for the list of received shares. The page [Sharing](sharing.md#how-it-flows) describes this step.

#### The check of the sender

Each person can write into an inbox. A message can thus tell a false sender and a resource of a different person. Before the
library shows a message, `InboxReader` looks for a proof that the sender owns the resource:

1. **The server names the owner.** The library sends a `HEAD` for the resource. When the answer has the header
   `Link: rel="solid:owner"`, this WebID must be the sender. No other check is necessary.
2. **The profile names the storage.** Without this header, the library reads the profile of the sender. The resource must be in
   one of the storages (`pim:storage`) of this profile. The storage must also be on the same site as the WebID.

"The same site" means that the last two parts of the host names are equal. Thus a provider can have the WebID at
`id.provider.example` and the storage at `storage.provider.example`. The check of the storage stops a person on the same server
who writes about the data of a neighbour.

The library reads the profile of the sender first without the sign-in, and then with it. Some servers, for example
`id.inrupt.com`, answer `401` when a user of a different provider reads a profile with a sign-in.

Two kinds of messages need no proof: the own decisions of the owner, and an `as:Reject`. A false `as:Reject` gives no access.
The reader also frequently cannot read a resource after the owner said no.

`listRequests` has a different check. The resource of a request must belong to the **reader**: it is in a storage of their
profile, or on the host of their WebID.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **The receiver has no inbox.** The error is `NoInbox`. `SharingManager` ignores it, because the access is there. The library
  never makes an inbox for a different person.
- **The own inbox does not answer.** The functions that list messages then give a failure, and not an empty list. After a
  `401` or a `403`, the errors are `InboxUnauthorized` and `InboxForbidden`, because something is wrong with the pod. The list
  is empty when the user has no inbox, or when there is no message in it.
- **Other people can write, but not read.** `ensureInbox` gives everybody the right to add a message (`acl:Append`), and not
  the right to read. It does this each time, and thus also corrects an inbox that a different app made.
- **Nobody can read the profile of the sender.** Then there is no proof, and the library skips the message. It writes this to
  the log.
- **`compactInbox` cannot delete a message.** It writes this to the log, and continues with the next one. It never deletes a
  message of a type that it does not know. A message without a time never goes away because of its age.
- **The pod has no WebSocket.** `subscribe` returns a failure. It also returns a failure without a signed-in user. After a
  `401`, the library gets a new token and tries one more time.
- **The socket closes with an error.** The `Flow` ends with this error. The library skips a text that it cannot read.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **`ShareNotificationProfile` changes the names.** It has the first part of the names of the messages, and the old words for
  the modes. All other parts of a message come from public vocabularies.
- **`NotificationTransport` is the base for messages of your own.** `RawNotification.objectsOf` reads each triple of a message.
- **A new kind of data needs no change here.** A data module gives its class as `resourceType` and a title as `resourceName`.
  The receiver gets both.
- **`subscribe` has only `WebSocketChannel2023`.** For example, a webhook needs a public address, and a phone does not have one.
- **There is no push to a phone that sleeps.** Android starts periodic work at most each 15 minutes. This is enough for messages
  that are rare, and it needs less power than an open connection.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

The tests of the messages about shares are in the module `sharing`. The tests of the protocol are in the module
`notifications`. Both use `FakeSolidResourceManager`, a pod in memory.

| File in `sharing` | What it checks |
|---|---|
| `InboxReaderGateTest` | The check of the sender: false offers go away, and offers with a proof stay. |
| `InboxReaderRequestsTest` | Only the requests for a resource of the reader stay. |
| `TypedShareNotificationTest` | The type and the title of an entity in a message, for the sender and for the receiver. |
| `CompactInboxTest` | Which messages `compactInbox` deletes. |
| `EnsureInboxTest`, `InboxNotifierTest` | How the library makes, finds and guesses an inbox. |
| `SolidShareNotificationProfileTest` | The names of the default profile, and a profile of your own. |

| File in `notifications` | What it checks |
|---|---|
| `NotificationTransportTest` | Each function, and the errors of the server. |
| `InboxDiscoveryTest` | All places where the address of an inbox can be. |
| `WebSocketChannel2023ClientTest` | How a channel opens, and that the token goes only to the server of the pod. |
| `RawNotificationParserTest`, `RawNotificationTest` | The parts of a message. |

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [Linked Data Notifications](https://www.w3.org/TR/ldn/): the inbox. The library finds the inbox of a receiver, sends messages
  to it, and reads the own inbox. It sends Turtle, although the specification asks a receiver only for JSON-LD. Each Solid
  server reads both.
- [Solid Notifications Protocol](https://solidproject.org/TR/notifications-protocol): the live changes of a resource.
- [WebSocketChannel2023](https://solid.github.io/notifications/websocket-channel-2023): the one kind of channel in this
  library.
- [Activity Streams 2.0](https://www.w3.org/TR/activitystreams-core/) and its
  [vocabulary](https://www.w3.org/TR/activitystreams-vocabulary/): the form of the messages. There are two differences: an
  `as:Undo` names the resource and not the offer, and a message can have an `acl:mode`.
- [Web Access Control](https://solidproject.org/TR/wac): the modes in a message, and the right to write into an inbox.
- [Solid Application Interoperability](https://solidproject.org/TR/sai): the class `interop:AccessRequest`.

</details>