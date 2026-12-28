---
title: Access control
description: What the pod enforces - WAC and ACP, their access modes, and how to find out what a user can do.
tags:
  - access control
  - wac
  - acp
---

# Access control

Your app changes the access with the functions on the page [Sharing](sharing.md). This page tells what the pod
does with them. Solid has two systems for access control, and pod servers use one or the other.

The library finds out which system a resource uses, and it writes the correct rules. Your code is the same for
both. You need to know the modes, and how to ask what a user can do before you show a button.

Reading of the access is in the module `resources`, and changes of the access are in `sharing`. Through Solid
Share, both are in `client`.

## What you can build

- A screen with the correct buttons: "Edit" only for a user who can edit.
- A folder where other people can add files, but cannot change them.
- A screen that shows who has access, directly from the rules of the pod.
- A repair for a resource whose owner lost the control.

## The modes

| Mode | Name | What the receiver can do |
|---|---|---|
| `READ` | View | read the resource, and list the members of a container |
| `APPEND` | Add | read, and add new items, but not change or delete what is there |
| `WRITE` | Edit | read, change and delete |

The library writes all modes that belong together: Add is Read and Append, Edit is Read and Write. If not, a
person could write a file, but not read it. When you read the access, you get one mode for each receiver.

**Control** is a fourth mode, and the library gives it to nobody. A person with this mode can change the rules,
and can thus take the access from the owner.

## Recipes

### Check what the user may do

```kotlin
when (val probe = resources.probeAccess(webId, uri)) {
    is AccessProbe.Accessible -> {
        val canEdit = ShareMode.WRITE in probe.modes
        render(canEdit = canEdit, owner = probe.ownerWebId)
    }
    AccessProbe.Denied -> hideResource()
}
```

The answer comes from the pod itself, from the header `WAC-Allow`. Direct to the pod, the call gives a
`SolidResult`: use `getOrThrow()`.

!!! danger "A failure is not a "no""
    When the connection stops, or when the server has a problem, the call fails. It does not give `Denied`. Do
    not show "no access" then: the user would lose buttons that they can use.

### Read who actually has access

```kotlin
val live = sharing.getGivenSharesForResource(webId, uri)
```

The answer comes from the rules of the pod, and not from the list of shares. Use it on a screen where the user
checks who has access.

### Make something private again

```kotlin
sharing.makePrivate(webId, uri)
```

This removes all shares of the resource, and only the owner has access. On a pod with ACP, a person who has
access to a container above keeps it. End the share of that container there.

### Repair a resource that lost its owner

```kotlin
sharing.repairOwnerControl(webId, uri)
```

Another program can write rules without the mode `Control` for the owner. Then nobody can change the access, also
not the owner. This call puts the mode back. It works only while the server still lets the owner write the
rules. The library itself never writes such rules.

### Know which backend a server uses

Normally your app does not need this. But it explains some differences between servers:

| | WAC | ACP |
|---|---|---|
| Servers | Community Solid Server, and most community pods | Inrupt ESS and PodSpaces |
| Where the rules are | in an `.acl` document next to the resource | in an Access Control Resource (ACR), often on a different host |
| How the library finds it | the header `Link: rel="acl"` | the same header |
| Members of a container | have the rules of the container, if they have none of their own | have the policies of the container and their own ones |
| How the library writes it | it replaces the document, with the condition `If-Match` | the same |

The library looks at the resource and uses the system that it finds. If there is none, the call fails with
`SolidError.UnsupportedAuthBackend`.

## How it flows

```mermaid
sequenceDiagram
    autonumber
    participant Lib as sharing
    participant Pod as Pod server

    Lib->>Pod: HEAD resource
    Pod-->>Lib: Link rel="acl"
    Lib->>Pod: GET the rules
    Pod-->>Lib: the document and its ETag
    alt the rules are on the same server, and their name does not end with .acr
        Note over Lib: WAC
        Lib->>Pod: PUT the .acl document, If-Match
    else the name ends with .acr, or the rules are on a different server
        Note over Lib: ACP
        Lib->>Pod: PUT the ACR, If-Match
    end
    Pod-->>Lib: 205
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `UnsupportedAuthBackend` | the server has neither WAC nor ACP, or the receiver is a group on a pod with ACP | you cannot share there, or select a person |
| `Forbidden` | the user does not have the mode `Control` for the resource | only the owner can change the access |
| `StaleAcl` | another app changed the rules at the same time, in three attempts | do the change again |
| `403`, but the list of shares says that the user has access | another app changed the rules | `getGivenSharesForResource` gives the truth |
| A person can still open a document after the end of the share | on a pod with ACP, the person has access to a container above | end the share of the container |
| Nobody can change the access, also not the owner | the rules do not have `Control` for the owner | `repairOwnerControl` |
| The receiver can write but cannot read | another program wrote only a part of the modes | share it again with this library |

## Under the hood

Each share changes a document with access rules on the pod of the owner. There are two kinds of such documents. With Web Access
Control (WAC), the document has rules of the class `acl:Authorization`. With Access Control Policy (ACP), it has policies and
matchers.

The library has both, behind one internal interface: `AccessBackend` in the module `resources`. The code for sharing uses only
this interface, and it does not know which kind of document it changes. The library looks at each resource to find the kind.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

The header `Link: rel="acl"` of a resource gives the address of its rules. The library never guesses this address. It writes the
rules as N-Triples. The examples below show the same triples as Turtle.

#### WAC: the `.acl` document

Each receiver has one `acl:Authorization` with the name `#share-{uuid}`. The rule `#owner` is always there too, because the
library writes it again with each change.

This is the ACL of a container. Bob can read it, and each person can add items to it, as in an inbox:

```turtle
@prefix acl:  <http://www.w3.org/ns/auth/acl#> .
@prefix foaf: <http://xmlns.com/foaf/0.1/> .

<https://alice.pod/shared/.acl#owner>
    a acl:Authorization ;
    acl:accessTo <https://alice.pod/shared/> ;
    acl:default  <https://alice.pod/shared/> ;
    acl:mode     acl:Read, acl:Write, acl:Control ;
    acl:agent    <https://alice.pod/profile/card#me> .

<https://alice.pod/shared/.acl#share-6f8a2c1e-9b47-4d02-8f3a-5e7d1b9c0a44>
    a acl:Authorization ;
    acl:accessTo <https://alice.pod/shared/> ;
    acl:default  <https://alice.pod/shared/> ;
    acl:mode     acl:Read ;
    acl:agent    <https://bob.pod/profile/card#me> .

<https://alice.pod/shared/.acl#share-b3d91f72-0c5e-4a68-9e21-7f4a6d8c3b10>
    a acl:Authorization ;
    acl:accessTo <https://alice.pod/shared/> ;
    acl:default  <https://alice.pod/shared/> ;
    acl:mode     acl:Append ;
    acl:agentClass foaf:Agent .
```

- **A public share** has `acl:agentClass foaf:Agent`.
- **A group** has `acl:agentGroup` with the address of the group.
- **A rule of a container** has `acl:accessTo` and also `acl:default`. With `acl:default`, the members of the container have the
  same rule. The rule of a single document has only `acl:accessTo`.

#### ACP: the ACR

Each share is a chain of three nodes with the same UUID: an access control, a policy and a matcher. This is the same container,
and Bob has the level *Edit*:

```turtle
@prefix acp: <http://www.w3.org/ns/solid/acp#> .
@prefix acl: <http://www.w3.org/ns/auth/acl#> .

<https://alice.pod/shared/.acr>
    a acp:AccessControlResource ;
    acp:resource            <https://alice.pod/shared/> ;
    acp:accessControl       <https://alice.pod/shared/.acr#ac-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55> ;
    acp:memberAccessControl <https://alice.pod/shared/.acr#ac-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55> .

<https://alice.pod/shared/.acr#ac-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55>
    a acp:AccessControl ;
    acp:apply <https://alice.pod/shared/.acr#policy-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55> .

<https://alice.pod/shared/.acr#policy-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55>
    a acp:Policy ;
    acp:allow acl:Read, acl:Write ;
    acp:allOf <https://alice.pod/shared/.acr#matcher-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55> .

<https://alice.pod/shared/.acr#matcher-2d7e0b9a-5c31-4f86-a04d-8b1c6e9f2a55>
    a acp:Matcher ;
    acp:agent <https://bob.pod/profile/card#me> .
```

- **A public share** has `acp:agent acp:PublicAgent` in the matcher.
- **A rule of a container** is there two times: with `acp:accessControl` for the container, and with `acp:memberAccessControl`
  for its members.
- **The modes** in `acp:allow` are the same as with WAC.
- **The owner** has a chain of the same form, with the modes Read, Write and Control.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

Your app does not see `AccessBackend`. It uses the functions of `SharingManager`, which also keep the list of shares and send the
messages. See [Sharing](sharing.md):

| Function | What it does with the rules |
|---|---|
| `createShare` | Writes one rule for the receiver. It replaces an older rule for the same receiver. |
| `updateShare` | Does the same with the new level. |
| `revokeShare` | Removes this receiver from the rules. All other people keep their access. |
| `getGivenSharesForResource` | Reads the rules. |
| `makePrivate` | Removes all receivers from the rules. Only the owner keeps the access. |
| `repairOwnerControl` | Gives the owner the modes Read, Write and Control again. All other rules stay. |

A user cannot read the rules of a resource that belongs to a different person. Thus `probeAccess` reads the header `WAC-Allow` of
the answer. Servers with ACP send this header too:

```kotlin
suspend fun probeAccess(webId: String, uri: String): SolidResult<AccessProbe>
```

There are three results:

- **`AccessProbe.Accessible(modes, ownerWebId)`**: the user has access.
- **`AccessProbe.Denied`**: the server answered `403` or `404`.
- **`SolidResult.Failure`**: the library does not know it, for example without a network or after a `5xx`. This does not mean that
  the user lost the access.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### The choice between WAC and ACP

`pickBackend` looks at the address of the rules, for each resource and each time:

- **WAC**, when the address is on the same host and port as the resource, and does not end with `.acr`.
- **ACP** in all other cases. Inrupt PodSpaces has the rules on `authorization.inrupt.com`. A Community Solid Server with ACP has
  `document.acr` next to the document.

When a resource has no link to its rules, the call fails with `SolidError.UnsupportedAuthBackend`.

#### A share with a person

The steps are the same for WAC and for ACP. The library reads the complete document, changes it, and writes it back with
`If-Match`:

1. It removes this receiver from the old rules.
2. It adds a rule for the owner, if there is none.
3. It adds the new rule.

All other triples stay as they are. The document can have rules of the server or of a different app, and the library must not lose
them.

With WAC, a resource without a document of its own has the rules of the nearest container that has one. When you share such a
resource, its first document must have these rules too. If not, all people with access to the container lose the access to this
resource. Thus the library copies the rules with `acl:default` from this container, with the names `#inherited-{n}`.

With ACP, this copy is not necessary: the policies of all containers above count for the resource too. For the same reason, the end
of a share for one document does not remove the access that comes from the share of its container.

#### A public share

The steps are the same. The receiver is `foaf:Agent` with WAC, and `acp:PublicAgent` with ACP. When you read the shares, both are
`ShareReceiver.Public`. The owner is never in the list of the receivers.

#### The end of a share

A rule of a different app can be for more than one person. The library removes only the receiver from such a rule. Thus the end of
the share with Bob does not change the access of Carol. The same is true for a new share: a new level for Bob does not change the
level of Carol.

With WAC, a rule can also be for more than one resource. The rule then stays for the other resources.

With ACP, a policy can also deny access, with `acp:deny` or `acp:noneOf`. The end of a share keeps such a policy. If not, the person
could get access from a policy for all people. A new share with this person removes the receiver from a policy with `acp:deny`,
because the share has no effect in other cases.

#### Implied modes

In WAC and ACP, `acl:Write` does not include `acl:Read`. A person with only `acl:Write` could write a file, but not open it. Thus
the library writes all modes of a level: *View* is Read, *Add* is Read and Append, and *Edit* is Read and Write.

There is one exception. In an inbox, each person can add a message, but only the owner can read. For this, the library calls
`grant` with `includeImpliedModes = false`.

When the library reads the rules, it does the opposite. Each receiver is in the list one time, with the strongest level. A mode
that a policy of ACP denies is not in the list.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

- **The owner cannot lose the access.** Each change writes the modes Read, Write and Control for the owner again.
  `repairOwnerControl` is for a document that a different program damaged. It works only when the server still lets the owner
  change the rules. If not, only the provider of the pod can help.
- **The library does not change rules that it cannot read.** When the server does not give the document, the call fails with this
  error. This is also true for the document of a container above. When the text of an ACR is not readable, the error is
  `UnsupportedAuthBackend`. If the library started with an empty document, all other people would lose their access.
- **Only a `404` means that there is no document yet.** A `401` or a `403` means that the user does not have the mode Control. A
  person with the level *Edit* can thus change a file, but not its access.
- **Two apps can change the rules at the same time.** The second one gets a `412`. The library then reads the rules again and does
  the change again. After three attempts, the call fails with `StaleAcl`.
- **Each change starts with the present rules of the server.** The library uses its cache only for a list of the access.
- **Some servers have only weak ETags**, for example the Node Solid Server. `If-Match` never works with a weak ETag. Thus the library
  writes without this condition there.
- **The rules of Inrupt need no request to a different server.** An ACR from Inrupt can be JSON-LD with the address of a context.
  Its server does not always give this context. `InruptAcrJson` reads such a document without it.
- **A group works only with WAC.** ACP has no groups. The call fails before it writes something.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

`AccessBackend` has five functions. These are their most important parameters:

```
interface AccessBackend {
    suspend fun grant(webId, resourceUri, mode, receiver, isContainer, includeImpliedModes = true)
    suspend fun revoke(webId, resourceUri, receiver, isContainer)
    suspend fun listAccess(webId, resourceUri): List<ReceiverAccess>
    suspend fun ensureOwnerOnly(webId, targetUri, isContainer)
    suspend fun reclaimOwnerControl(webId, targetUri, isContainer)
}
```

For a third kind of access rules, write a class with these functions, and add it to `pickBackend`. The code for sharing does not
change. The class must obey these rules:

- After each change, the owner has Read, Write and Control.
- `grant` replaces the old rule of the same receiver.
- `grant` and `revoke` do not change the access of other people.
- `listAccess` gives each receiver one time, and never the owner.
- When a different app changed the document at the same time, the class starts again.
- A document that the class cannot read stays as it is.

The interface is internal (`@InternalSolidApi`), because an incorrect class can damage the access rules of a user.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

The tests are in the module `resources`. They use `InMemoryAccessPod`, a pod in memory with documents for the rules. It can refuse a
request, give a text that nobody can read, and send weak ETags.

| File | What it checks |
|---|---|
| `WacBackendTest` | Which rules the library writes, the rules of a container for its members, a `412` and weak ETags. It also has rules of other apps for more than one person. |
| `AcpBackendTest` | The same with policies, also with `acp:anyOf`, `acp:deny` and `acp:noneOf`. |
| `AuthBackendDiscoveryTest` | The choice between WAC and ACP. |
| `InruptAcrJsonTest`, in `http` | The JSON-LD of Inrupt. |
| `SharingEngineTest`, in `sharing` | A new share loses its access again when the library cannot write the list of shares. A private resource has no other people. |
| `SolidServerTest`, in `auth` | Both kinds of rules on a real server, also rules of a different app. See [Contributing](../project/contributing.md#against-a-real-server). |

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [Web Access Control](https://solidproject.org/TR/wac): the library writes rules for a person, for a group and for all people. It
  keeps rules of a different form, for example with `acl:origin` or `acl:AuthenticatedAgent`, but it does not write them.
- [Access Control Policy](https://solidproject.org/TR/acp): the library writes policies with `acp:allow`, `acp:allOf` and
  `acp:agent`. It also understands `acp:anyOf`, `acp:noneOf` and `acp:deny`, but it does not write them. It cannot see a policy that
  is in a different document.
- [Solid Protocol](https://solidproject.org/TR/protocol): the header `WAC-Allow`. `probeAccess` joins the modes of the user and the
  modes for all people. A resource that opens without this header counts as *View*.

</details>