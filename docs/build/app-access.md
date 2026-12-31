---
title: App access
description: What your app asks the user for - a level on the complete pod, on folders, or on a data module - and what each verb needs.
---

# App access

This page is for an app that goes **through Solid Share**, with the module `client`. The user decides what
such an app can do with the pod:

1. Your app sends a request.
2. The user approves it on the consent screen of Solid Share, and can change it there.
3. Solid Share checks each call of your app against this grant.
4. The user can reduce or remove the access later.

An app that goes direct to the pod has no such limit. It has the session itself, thus it can do all that the account
can do.

```kotlin title="build.gradle.kts"
dependencies {
    --8<-- "bom.kts"
    implementation("com.erfangholami.solidservices:client")
}
```

The types of a request and of a grant are in the package `com.erfangholami.solidservices.ipc.grant`.

!!! tip "Ask for the least that you need"
    Many users refuse a request for the complete pod with Full access. A request for one folder with Edit tells the user what
    your app is for.

## The four levels

Each level includes the one before it.

| Level | What it allows |
|---|---|
| **View** | Read a resource, list a container, read a data module |
| **Add** | Make new resources in a container, and change nothing that is already there |
| **Edit** | Write, replace, patch and delete |
| **Full access** | All that Edit allows, and also: share with other people, change the access rules, and send messages as the user |

`Add` is the level for an upload. An app that only puts photos into one folder does not need the right to change or delete
the photos that are already there.

## The three targets

A grant is a list of entries. Each entry is a target with a level. Your request names its targets in the same way, but its
paths start at the storage of the account. Your app cannot know the address of the pod before the user selects the account.

=== "The complete pod"

    ```kotlin
    AccessRequest(
        level = AccessLevel.EDIT,
        targets = listOf(RequestedTarget.Pod),
    )
    ```

    All that the account can reach. This is the default when your app sends no request. A file manager or a backup app
    needs it.

=== "A folder or a file"

    ```kotlin
    AccessRequest(
        level = AccessLevel.EDIT,
        targets = listOf(RequestedTarget.Path("notes/"), RequestedTarget.Path("notes-archive/")),
    )
    ```

    Solid Share adds the path to the storage of the account that the user selects. A path with a `/` at the end is a folder
    with all that is in it. A path without it is one resource.

=== "A data module"

    ```kotlin
    AccessRequest(
        level = AccessLevel.ADD,
        targets = listOf(RequestedTarget.Module(DataModuleId.CONTACTS)),
    )
    ```

    The contacts or the tickets, at each place where the pod has them. Solid Share finds these places in the type index, thus
    the grant is still correct when the data moves.

## Asking for it

The request is a part of the sign-in. The user sees it when they select the account:

```kotlin
private val authorize = registerForActivityResult(
    AuthorizeWithSolid(
        AccessRequest(
            level = AccessLevel.EDIT,
            targets = listOf(RequestedTarget.Path("notes/")),
            reason = "Your notes are kept in your pod under notes/.",   // (1)!
        ),
    ),
) { result ->
    when (result) {
        is SolidSignInResult.Authorized -> onSignedIn(result.webId, result.grant)   // (2)!
        SolidSignInResult.Dismissed -> Unit
        is SolidSignInResult.Failed -> show(result.exception)
    }
}
```

1. One sentence that the user sees below the request. Tell what your app does with the data, and not that it needs a
   permission.
2. What the user approved. It can be less or more than your request, thus read it.

Without a request, your app asks for the complete pod at the level Edit. This is correct only for an app
that really works in the complete pod.

## Reading the grant back

The user can change the grant in Solid Share at each time. Thus read the grant again, and do not remember your request.

```kotlin
val account = Solid.getSignInClient(context).getAccount(webId) ?: return startSignIn()
val grant = account.grant

grant.podLevel()                            // the level on the complete pod, or null
grant.levelOnModule(DataModuleId.CONTACTS)  // the level on a data module, or null

grant.levelOn("https://alice.pod.example/notes/") { emptyList() }   // (1)!
```

1. The level on one resource, or `null`. The second argument gives the containers of a data module, and only the host knows
   them. With `{ emptyList() }`, the answer comes from the entries for the pod and for resources.

Use the grant to hide what your app cannot do. For a feature that needs Full access, show the reason, and do not let the call
fail.

## What each verb needs

Solid Share checks each call. The names in these tables are the names of the functions in `client`.

=== "Resources"

    | Function | Level |
    |---|---|
    | `read`, `readStream`, `head`, `exists`, `listContainer`, `readContainer`, `probeAccess` | **View** on the resource |
    | `createInContainer`, `post` | **Add** on the container |
    | `create`, `update`, `patch`, `patchRaw`, `putRaw`, `writeStream`, `delete`, `deleteContainer`, `ensureContainer` | **Edit** on the resource |
    | `rename` | **Edit** on the old and on the new address |
    | `copy` | **View** on the source, and **Edit** on the destination |
    | `move` | **Edit** on the source and on the destination |
    | each function, on a document with access rules | **Full access** on this document |
    | `getWebId` | **View** on one or more targets |
    | `readPublic`, `headPublic` | nothing, because these calls have no credentials |

    A document with access rules decides who can reach the data. Its address has `.acl` or `.acr` at the end, or `?ext=acl` or
    `?ext=acr`.

=== "Contacts & tickets"

    | Function | Level |
    |---|---|
    | `list`, `get`, `getPhoto`, `findByWebId`, `listTickets`, `getTicket`, `getTicketArtifact` | **View** on the module |
    | `create`, `ensureDefault`, `ensureContainer`, `createTicket` | **Add** on the module |
    | `update`, `rename`, `delete`, `setPhoto`, `removePhoto`, `addMember`, `removeMember`, `updateTicket`, `deleteTicket`, `putTicketArtifact` | **Edit** on the module |

    A grant on a module covers the containers of the module, and nothing else. Thus Solid Share also checks each address in the
    call:

    - A read needs the level on the address. For an address book, it needs the level on the container of the book.
    - A change needs the level on the container of the address.
    - For a photo or a contact in another place, your app also needs a grant on that resource. Without this grant, a list
      does not have the contact.

    When your app gives a `container` for a new address book or a new ticket, the check is only on this container.

=== "Sharing"

    | Function | Level |
    |---|---|
    | `createShare`, `updateShare`, `revokeShare`, `makePrivate`, `repairOwnerControl`, `getGivenSharesForResource`, `purgeGivenShares`, `acceptShareRequest`, `rejectShareRequest`, `publishCatalogEntry`, `removeCatalogEntry` | **Full access** on the resource |
    | the lists of given and received shares, `getAccessGrants`, `getOwnerCatalog` | **Full access** on the complete pod |

    A share gives access to another person. Thus no lower level is sufficient.

=== "Notifications"

    | Function | Level |
    |---|---|
    | `listNotifications`, `listRequests` | **View** on the complete pod |
    | `deleteNotification`, `compactInbox` | **Edit** on the complete pod |
    | `sendOffer`, `sendUpdate`, `sendUndo`, `sendRequest`, `sendAccept`, `sendReject`, `recordDecisionGranted`, `recordDecisionRejected`, `ensureInbox` | **Full access** on the complete pod |

    The inbox belongs to the account and not to one resource, thus these checks are on the complete pod. A message goes out in
    the name of the user, and `ensureInbox` changes the access rules of the inbox. This is why they need Full access.

## When a call is outside the grant

It fails with a `NotPermissionException`. The message tells what your app has, and what the call needs:

```
Granted VIEW on https://alice.pod.example/notes/; this call needs EDIT.
```

This is not a problem to report. Ask the user again:

```kotlin
try {
    resources.update(webId, resource)
} catch (e: SolidException.SolidResourceException.NotPermissionException) {
    explainAndRelaunchAuthorize()   // with an AccessRequest for what the feature needs
}
```

To get more access, launch `AuthorizeWithSolid` again with a larger request. The user sees the new request, and decides again.

## Revoking

Both sides can end the access:

- **The user**, in the tab Apps of Solid Share. The user can also change the level there, or remove one target.
- **Your app**, with `signIn.disconnectFromSolid(webId)`. This removes only the grant of your app. The user stays signed in,
  and the other apps keep their access.

The end is effective with the next call. A call that already runs comes to its end.

## Where a grant lives

A grant is on the device, in Solid Share, and it is not on the pod. Thus it does not go to a second device. A user with a phone
and a tablet approves your app on both.

It is normal that there is no grant yet, and it is not an error. Check it with `signIn.getAccount(webId)?.grant`. When it is
`null`, launch `AuthorizeWithSolid`.

There are two reasons not to write a grant to the pod:

- It is for one app on one device, and another device cannot use it.
- Each person who can read the container could see which apps the user has.

## How the host names your app

Solid Share shows the name and the icon of your app in its list. It reads them from Android each time. After an update of your
app, the list thus shows the new name and the new icon.

Since Android 11, an app does not see the other apps on the phone. `client` solves this for both sides, and
you add nothing to your manifest:

- It has a `<queries>` entry for Solid Share, thus your app finds it.
- It has a service with the name `SolidClientMarkerService`, thus Solid Share finds your app. This service
  does nothing.
