---
title: How it works
description: What happens between a call of your app and the pod - the two ways, the sign-in, the tokens, the grants, sharing and the inbox.
---

# How it works

This page shows what happens at run time. You do not need it for your first app, but it explains most
surprises.

## The two ways

**Through Solid Share**, your app never talks to the pod. It calls Solid Share over Android IPC, and Solid
Share makes the request.

```mermaid
graph LR
    subgraph phone ["The phone"]
        A["Your app<br/>(client)"]
        B["Solid Share<br/>(host)"]
    end
    C["Pod server"]
    D["OpenID provider"]

    A -- "IPC (AIDL)" --> B
    B -- "HTTPS with proofs" --> C
    B -- "sign-in, new tokens" --> D
```

- **One sign-in.** The user signs in one time, and all Solid apps on the phone use this account.
- **No token in your app.** The tokens and the keys do not leave Solid Share.
- **Access with limits.** Solid Share checks each call against what the user gave to your app.

**Direct to the pod**, your app holds the session. The code for the pod is the same in both cases: Solid
Share is built on the same modules.

```mermaid
graph LR
    A["Your app<br/>(auth, resources, …)"] -- "HTTPS with proofs" --> B["Pod server"]
    A -- "sign-in, new tokens" --> C["OpenID provider"]
```

## The sign-in

Through Solid Share, your app opens one screen, and Solid Share does the rest:

```mermaid
sequenceDiagram
    actor User
    participant App as Your app
    participant Host as Solid Share
    participant Browser
    participant IdP as OpenID provider
    participant Pod as Pod server

    App->>Host: AuthorizeWithSolid(request)
    Host->>User: The accounts, and what the app asks for
    opt No account yet
        Host->>IdP: Read the configuration of the provider
        Host->>Browser: Open the page for the sign-in
        User->>Browser: Name and password
        Browser->>Host: Code
        Host->>IdP: Code and proof
        IdP-->>Host: Tokens that belong to the key of this account
        Host->>Pod: Read the WebID document
    end
    User->>Host: Approve, or change the access first
    Host-->>App: Authorized(webId, grant)
```

Direct to the pod, your app does the part between `Host`, the browser and the provider. The module `auth`
has the code for it.

The session stays after a restart. On Android, it is in a file that is encrypted with a key of the Android
Keystore (AES-256-GCM). On iOS, it is in the Keychain.

!!! tip "Give your app a stable identity"
    Without a client ID, the library registers your app at the provider during each new sign-in. Some
    providers delete such a registration after a day, and the session ends with it. A
    [Client ID Document](../reference/client-id-document.md) prevents this, and the user then sees the name
    of your app at the provider.

## Proofs and tokens

A stolen token must be useless. Therefore the library uses
[DPoP](https://datatracker.ietf.org/doc/html/rfc9449) with each provider that supports it. Each account has
a key of its own, and this key cannot leave the device. Each request has two headers:

| Header | Content |
|---|---|
| `Authorization: DPoP <token>` | the access token of the provider |
| `DPoP: <proof>` | a small signed text, for only this request: its method, its address and its time |

A server can ask for a nonce in the proof. The library then sends the request again with it.

A provider without DPoP gives a normal Bearer token. The library sends it without a proof. Your app does
not see the difference.

## A call through Solid Share

`client` binds to five services of Solid Share: sign-in, resources, data modules, sharing and
notifications. It finds each of them by the action of an intent, inside the package of Solid Share.

```mermaid
sequenceDiagram
    participant App as Your app
    participant Client as client
    participant Host as Solid Share
    participant Pod as Pod server

    App->>Client: resources.read(webId, uri, NoteRDF::class.java)
    Client->>Host: Bind to the service, if there is no connection
    Client->>Host: The call
    Note over Host: The grant of your app must cover<br/>a read of this resource.
    Host->>Pod: GET with token and proof
    Pod-->>Host: The document (Turtle)
    Host-->>Client: The resource
    Client-->>App: NoteRDF
```

Each call waits for the connection, thus you do not need to wait for it yourself. A call that the grant
does not cover fails with a `NotPermissionException`, and Solid Share sends no request. See
[App access](../build/app-access.md).

## More than one account

A user can have more than one account, for example a private pod and a pod for work. Each call has a WebID as
its first argument, and this WebID selects the session.

```mermaid
sequenceDiagram
    participant App as Your app
    participant Lib as Solid Share, or the library
    participant Pod1 as alice.pod.example
    participant Pod2 as bob.pod.example

    App->>Lib: read(webId of Alice, uri)
    Lib->>Pod1: GET with the session of Alice
    App->>Lib: read(webId of Bob, uri)
    Lib->>Pod2: GET with the session of Bob
```

Keep the WebID that you get from the sign-in, and give it to each call.

## A request, step by step

For each request, the library does these steps:

1. It gets a new access token when the old one ends soon. More than one call can wait for the same refresh.
2. It adds the headers for the token and the proof.
3. It sends the request, and it follows a redirect itself. The credentials go only to the server of the
   first address.
4. It sends the request again when the server asks for a nonce, or when it says that the token is too old.
5. It reads the answer. An RDF document can be Turtle, JSON-LD, N-Triples or N-Quads.
6. It gives you a value, or a problem with a type. It does not throw an exception for a problem of the
   server. (`client` changes the problem into a `SolidException`, because an answer of a service has no other
   form.)

A write can have a condition. You give the ETag of your last read to `ifMatch`, and the server refuses the
write when another app changed the resource in the meantime.

## The access of your app

Before your app gets something from a pod, the user must agree. The agreement tells **what** and **where**,
and it is not only a "yes":

```mermaid
sequenceDiagram
    participant App as Your app
    participant Host as Solid Share
    actor User

    App->>Host: AuthorizeWithSolid(AccessRequest)
    Host->>User: "This app wants Edit on notes/ in your pod"
    alt The user agrees
        User->>Host: Selects an account, and can reduce the access
        Host->>Host: Stores the grant on this phone
        Host-->>App: Authorized(webId, grant)
    else The user closes the screen
        Host-->>App: Dismissed
    end
```

The user sees all grants on the tab **Apps** of Solid Share, and can reduce or remove them there. Your app can
remove its own with `disconnectFromSolid(webId)`.

An app that goes direct to the pod has no such limit. It can do all that the account can do.

## Sharing with other people

The access of an app and the access of a person are two different things. When a user shares a resource, the
library writes a rule into the access control of the pod. The other person then uses their own account to
read the resource, with any Solid app.

- **Two systems.** A pod uses Web Access Control (`.acl`) or Access Control Policy (`.acr`). The library
  finds out which one, and it writes the correct one.
- **Three levels.** **View** reads. **Add** also makes new resources in a folder. **Edit** also changes and
  deletes.
- **Who gets access.** One person by their WebID, a group, or everybody.
- **Folders.** The access to a folder is also the access to all in it.
- **A list on the pod.** The library keeps the shares in two private files, below `solidshare/` in the pod.
  Thus an app can list them without a search through the complete pod. It can make the lists again from the
  rules.
- **Links.** A share link or a QR code brings a share to a person who is not in your contacts.

[Sharing](../build/sharing.md) has the details.

## The inbox

Two pods tell each other about a share through an inbox
([Linked Data Notifications](https://www.w3.org/TR/ldn/)). Everybody can put a message into the inbox of a
person, but only the owner can read it.

```mermaid
sequenceDiagram
    actor Bob
    participant BInbox as Inbox of Bob
    participant AInbox as Inbox of Alice
    actor Alice

    Bob->>AInbox: "May I read this resource?"
    Alice->>AInbox: Reads the requests
    alt Alice agrees
        Alice->>Alice: Writes the rule for Bob
        Alice->>BInbox: "Yes, View"
    else Alice does not agree
        Alice->>BInbox: "No", with a reason
    end
    Bob->>BInbox: Reads the messages
```

The sender of a message can write any name into it. Therefore the library checks each message before your app
sees it: the person who offers a resource must be its owner.

Nothing tells your app about a new message. Read the inbox when the user opens your app, and from time to
time in the background. [Notifications](../build/notifications.md) has an example.
