---
title: Errors
description: Each error of Solid Services on both ways to a pod - what causes it, and what you do about it.
tags:
  - reference
  - errors
---

# Errors

How a call tells you about a failure depends on your way to the pod:

=== "Through Solid Share"

    A call **throws** a subtype of `SolidException`. The class is sealed, thus a `when` over it is complete.

    ```kotlin
    try {
        val note = resources.read(webId, uri, SolidRDFResource::class.java)
    } catch (e: SolidException.SolidResourceException.NotPermissionException) {
        askForMoreAccess()
    } catch (e: SolidException) {
        show(e)
    }
    ```

=== "Direct to the pod"

    A call returns a `SolidResult`. It has a value or a `SolidError`, and it throws nothing.

    ```kotlin
    when (val result = resources.read<SolidRDFResource>(webId, uri)) {
        is SolidResult.Success -> show(result.value)
        is SolidResult.Failure -> when (result.error) {
            is SolidError.NotFound -> showEmpty()
            is SolidError.NotAuthenticated -> signInAgain()
            else -> show(result.error)
        }
    }
    ```

    `getOrThrow()` gives the value, or throws a `SolidResultException`. Its property `error` has the
    `SolidError`.

!!! tip "The message is for you, and not for the user"
    The text of an error is in English, and it can have the address of a resource in it. Look at the type or
    at the `code`, and show a text of your own.

## Through Solid Share: `SolidException`

```
SolidException
├── SolidAppNotFoundException            Solid Share is not installed
├── SolidAppOutdatedException            Solid Share is too old
├── SolidServiceConnectionException      no connection to Solid Share
├── SolidNotLoggedInException            no session for this WebID
├── SolidResourceException
│   ├── NotPermissionException           the user did not allow this call
│   ├── NotSupportedClassException       the type is not known
│   ├── NullWebIdException               the call had no WebID
│   └── UnknownException                 all other errors
└── SolidSharingException
    ├── AccessDeniedException            no access to a shared resource
    ├── NoInboxException                 the receiver has no inbox
    ├── InboxUnauthorizedException       the inbox of the receiver answered 401
    ├── InboxForbiddenException          the inbox of the receiver answered 403
    ├── NotificationDeliveryException    the message did not arrive
    ├── ImpersonationDetectedException   the sender of a message is false
    ├── StaleAclException                the access rules changed
    └── UnsupportedAuthBackendException  the pod cannot do this operation
```

### Connection and session

| Exception | Cause | What to do |
|---|---|---|
| `SolidAppNotFoundException` | Solid Share is not on the phone, or only the old Android Solid Services app is there | offer `Solid.hostInstallIntent(context)` |
| `SolidAppOutdatedException` | the user has an old Solid Share, for example 0.5, and your app has `client` 1.0 | offer the same Intent, with the text "Update Solid Share" |
| `SolidServiceConnectionException` | the connection did not start in ten seconds, or it stopped during the call | do the call again. The client connects again on its own. |
| `SolidNotLoggedInException` | the account is signed out in Solid Share, or its session is at its end | start the sign-in again |
| `NullWebIdException` | the call had no WebID | keep the WebID of the sign-in, and give it to each call |

### Permission

| Exception | Cause | What to do |
|---|---|---|
| `NotPermissionException` | the grant of your app does not include this call. The message names what your app has and what the call needs. | start `AuthorizeWithSolid` with an `AccessRequest` that names what you need. See [App access](../build/app-access.md). |
| `UnknownException` with `403` in its message | the grant is sufficient, but the pod refused: the user has no access to the resource, or is not its owner | only the owner can change the access |
| `AccessDeniedException` | the user opened a link to a resource, and the pod gives no access to it | offer to ask the owner: see [Notifications](../build/notifications.md#ask-someone-for-access) |

### All other answers of the pod

An answer such as `404` or `412` arrives as an `UnknownException`, with the answer in its message. To see if a
resource is there, use `exists` or `probeAccess`, and do not look for text in a message.

## Direct to the pod: `SolidError`

Each `SolidError` has:

- `code`: a value of `SolidErrorCode` that does not change between versions.
- `message`: a text for you.
- `httpStatus`: the status of the server, when a server answered.
- `retryable`: `true` when the same request can succeed later.
- `cause`: the exception below it, when there is one.

### Answers of a server

| Error | Status | What to do |
|---|---|---|
| `Unauthorized` | 401 | the pod does not accept the session for this resource. If the resource belongs to another person, ask for access. |
| `Forbidden` | 403 | the user has no access to this resource, or wants to change a share and is not the owner |
| `NotFound` | 404, 410 | the resource is not there |
| `MethodNotAllowed` | 405 | the server does not allow this operation here |
| `Conflict` | 409 | for example, a container with members cannot be deleted |
| `PreconditionFailed` | 412 | another app changed the resource after you read it. Read it again, put your change into it, and write it. |
| `RateLimited` | 429 | wait, and try again |
| `ServerError` | 500 to 599 | try again later |
| `UnexpectedResponse` | all others | look at `status` |

### No answer, or an answer that is not usable

A function that gives a list fails with one of these errors, and does not give an empty list. An empty list
means that there is nothing that the user can read. Thus keep the data that your app already has, when a list
fails.

| Error | Cause |
|---|---|
| `NotAuthenticated` | no session for this WebID, or the session is at its end. The library sends no request. Start the sign-in again. |
| `Network` | no connection to the server |
| `Timeout` | the server was too slow |
| `Tls` | the certificate of the server is not correct |
| `Malformed` | the answer is not correct RDF or JSON. The cause names the line and the column. |
| `Cancelled` | your app cancelled the coroutine |
| `Unknown` | all other failures. `cause` has the exception. |

### Access and sharing

| Error | Cause | What to do |
|---|---|---|
| `AccessDenied` | the user opened a link to `resourceUri`, and the pod gives no access to it | offer to ask the owner: see [Notifications](../build/notifications.md#ask-someone-for-access) |
| `AccessIndeterminate` | the library could not find out if the user has access | try again later. Do not show "no access". |
| `NoInbox` | the receiver has no inbox | the share is there, but the receiver gets no message. Send a link. |
| `InboxUnauthorized`, `InboxForbidden` | the inbox of the receiver refused the message | the same |
| `NotificationDelivery` | the message did not arrive | the share is there. You can send the message again. |
| `ImpersonationDetected` | the sender of a message is not the owner of the resource | ignore the message |
| `StaleAcl` | another app changed the access rules at the same time | read the shares again, and do the change again |
| `UnsupportedAuthBackend` | the pod uses neither WAC nor ACP, or it cannot do this operation. An example is a share with a group on a pod with ACP. | select another receiver |

## Errors that are bugs in the app

| What you see | Cause | What to do |
|---|---|---|
| `IllegalArgumentException`: "The library does not know the type …" | the library cannot make an object of your class | see [Read a document as your own type](../build/resources.md#read-a-document-as-your-own-type) |
| `TransactionTooLargeException` | a large file as one array of bytes, through Solid Share | use `readStream` and `writeStream` |
| `RdfSyntaxException` | your own text is not correct RDF | the message names the line and the column. See [RDF](../build/rdf.md). |
| `UnsupportedRdfFormatException` | no installed format has this media type | [add a format](../build/rdf.md#replace-or-add-a-syntax) |

## A failure is not a "no"

`probeAccess` gives `Denied` only when the pod says so. When the pod gives no clear answer, it fails. Do not
show "no access" then: the user would lose buttons that they can use.

## The server does something strange?

Pod servers are different. [Troubleshooting](../project/troubleshooting.md) has a list of what we know.
