# Changelog

All notable changes to this project are documented here.

## [1.0.0] — unreleased

**Android Solid Services is now Solid Services.** The library has a new name, it works on Android and on
iOS, and it comes in small modules: an app takes only the parts that it needs. **This version also
corrects places where the library sent credentials to a wrong server**; see "Security". It has all
corrections of 0.8.2.

The names of all packages and artifacts change. The script `docs/project/migrate-to-1.0.0.py` changes them
in your code, and the [upgrade guide](https://androidsolidservices.erfangholami.com/latest/project/upgrading/)
has all steps.

**An app with `client` 1.0 needs a Solid Share with `host` 1.0, and the other way round.** The names in the
messages between the two apps change. The users of an app stay signed in after the update, and Solid Share
keeps the access that a user gave to an app.

### Modules

The group is `com.erfangholami.solidservices`. The artifact `bom` has the versions of all others.

| Artifact | Its use | Platforms |
|---|---|---|
| `client` | the pod of the user through Solid Share | Android |
| `compose` | the sign-in button | Android |
| `auth` | a sign-in of your own app at the provider (Solid-OIDC) | Android, iOS |
| `resources` | files, containers, RDF documents, access rules, type indexes | Android, iOS |
| `sharing` | shares, share links, and the notifications about shares | Android, iOS |
| `contacts`, `tickets` | address books and tickets | Android, iOS |
| `notifications` | the inbox (LDN) and live updates | Android, iOS |
| `datamodule` | the engine for a kind of data of your own | Android, iOS |
| `host` | what an app needs to serve other apps, as Solid Share does | Android |
| `core`, `http` | the common types, and the requests with DPoP | Android, iOS |
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | RDF, Turtle and JSON-LD in pure Kotlin | Android, iOS, JVM |
| `sharing-model`, `contacts-model`, `tickets-model` | the types without the code for the pod | Android, iOS |
| `ipc` | the messages between `client` and `host` | Android |

A module brings the modules that it needs. An app with `client` does not get the sign-in or the code for
the pod, and an app with `resources` does not get contacts, tickets or sharing.

### Security

- **`readStream` sends credentials only to the server of the resource.** After a redirect, it sent the
  access token and a DPoP proof also to another server.
- **The WebSocket client sends credentials only to the server of the subscription service.** Before, a
  service could name another server, and that server got them.
- **A container list no longer leads the library out of the container.** A server writes this list, and it
  can name each address. The recursive delete, the copy, the scan for shares and the `HEAD` requests of
  `listContainer` now stay inside the container. A container that lists itself no longer causes a loop.
- **The report about a damaged session file shows no text of this file.** The message of the exception
  could hold a part of the file, and the file holds tokens. An app gives this report to its telemetry.
- **`revokeShare` takes the access away in each case.** On a server with weak ETags, for example a Node Solid
  Server, the library did not see the rules of an ACL. On a pod with ACP, it did not see a matcher without a
  type. The call reported success, but the access stayed. A share with a lower level kept the higher one, and
  the person was not in the list of shares.
- **`makePrivate` removes the other people also on a pod with ACP.** Before, it changed nothing there when the
  owner had access.
- **The list of shares names a second owner.** A rule of another app can give Read, Write and Control to the
  user and to a second person. The library did not show this person, and `makePrivate` kept the rule.
- **`removeCatalogEntry` tells when an entry stays public.** Before, it reported success when the library could
  not read the catalog, for example without a network. Each person could still read the entry.
- **An app with the level Edit can no longer change access rules.** Through Solid Share, an app with Edit on a
  folder could write the document with the rules of this folder, for example `.acl`. It could thus open the folder
  for other people. `host` now needs Full access for each call on such a document. An attachment of a ticket or a
  contact is also never such a document.
- **The links of an address book do not lead a change to another place.** Another person or app can write these links.
  The library changed the document that a link named, also outside the address book. It now changes only the lists and
  the groups in the container of the address book. When the book names a list in another place, a change fails with
  `SolidError.Malformed`.
- **An app gets only the contacts that its grant covers.** An address book can list a contact in another place. `host`
  gave such a contact to the app, also when the grant did not cover its address.

Each app that uses `api` 0.8.2 or older has these faults, also a host app.

### Breaking changes

- **All packages and artifacts have new names.** `shared` and `api` are gone: their code is in the modules
  above. The packages start with `com.erfangholami.solidservices`.
- **The messages between `client` and `host` have new names**, thus 0.8 and 1.0 do not work together. A
  `client` 1.0 with an old Solid Share gives the new `SolidAppOutdatedException`, and
  `Solid.isHostInstalled` is `false`.
- **`SignInButton` is in the module `compose`.** `client` does not bring Compose and AppAuth any more.
- **`Solid` is an `object`.** Java code writes `Solid.INSTANCE` in place of `Solid.Companion`.
- **`SharingException` is gone.** The sharing functions give a `SolidError`, as all others do. The
  functions of `NotificationsManager` do this too: before, their errors were all `SolidError.Unknown`.
- **`getInstance` of a manager belongs to its session.** Before, a call with a second session gave the
  manager of the first one. The parameter `auth` has the name `session`.
- **The managers take a `SolidSession` in place of an `Authenticator`.** `Authenticator` is a
  `SolidSession`, thus a normal call compiles without a change.
- **`encodeUri` and `encodeUriString` are gone.** `encodeIri` does the same without `java.net.URI`.
- **`addressBookUriForContact` is gone.** It guessed the address of the book from the address of a contact,
  and this is wrong for the data of other apps.
- **`StreamingResource` is an `AutoCloseable`** and not a `java.io.Closeable`.
- **A malformed address gives `SolidError.Malformed`.** Before, some functions threw an
  `IllegalArgumentException`.
- **A list fails when the pod does not answer.** Before, the lists of tickets, address books and messages were
  empty then, and `findByWebId` found nobody. An app with a copy of the data could thus delete this copy. An empty
  list now means that there is nothing that the user can read.
- **`ensureInbox` of `client` needs Full access on the pod.** Before, View was sufficient, but the function changes
  the access rules of the inbox. A read of a document with access rules also needs Full access now.
- **`RDFResource.parseJsonLd` lost its parameter `i18nDirection`.** The reader always keeps the text
  direction. The function does not use the network: a document with an unknown remote context throws
  `RdfDocumentRequiredException`. `SolidResourceManager` loads such a context itself.
- **`RDFResource.getEntity()` writes the syntax of `getContentType()`.** Before, it wrote JSON-LD for
  each content type. A resource that you make yourself still has the type `application/ld+json`, and
  `WebId.writeToString` still writes JSON-LD.
- **An RDF document that is not correct is a `SolidError.Malformed`.** Before, it was
  `SolidError.Unknown`. The message names the line and the column, and never shows data of the document.
- **The constructors with a `Parcel`, `IriUtils.toUriOrNull` and `SolidNonRDFResource.getCreatedTime` are
  gone.** Common code has no Android or JVM types, and the last one was always empty.
- **`IriUtils.resolve` follows RFC 3986** and not the older RFC 2396. The two differ for an empty
  reference, for a reference that is only a query, and for too many `..` segments.
- **`IriUtils.canonical` compares more exactly.** An escaped slash (`%2F`) stays different from `/`, and an
  escape that is not UTF-8 stays as it is. A `..` above the root goes away.
- **`NonRDFResource.close()` throws the `IOException` of the stream.** Before, it threw an
  `UncheckedIOException` with the first one as its cause.
- **The problems of a sign-in and of a refresh have the class `OidcException`** in the reports of the
  telemetry. Before, it was `AuthorizationException` of AppAuth. The attributes stay the same.
- **A build of this project from source uses `-PlibraryVersion`** in place of `-PassVersion`.

### Features

- **Users sign in on iOS.** `Authenticator.getInstance().signIn(…)` opens the page of the provider in the
  browser sheet of iOS, and gives the WebID of the user. The sessions are in the Keychain. The DPoP key is
  in the Secure Enclave when the device has one. The folder `ios-sample` has an app that shows it.
- **Resources, sharing, notifications, contacts and tickets work on iOS** with the same functions. Each
  platform has an HTTP engine of its own: OkHttp on Android, and `NSURLSession` on iOS.
- **`SolidAccounts` is new.** It has each function of `Authenticator` that needs no browser. Code for both
  platforms can use it for the accounts of the user. The `Authenticator` of each platform extends it.
- **You can replace the RDF code.** `rdf-core` has the interface `RdfFormat` and no parser. Implement it
  and call `SolidRdf.install(SolidRdf.defaults + MyFormat())` to replace a syntax, or to add one.
- **`rdf-turtle` and `rdf-jsonld` pass the W3C test suites** for Turtle 1.1, N-Triples, N-Quads and
  JSON-LD 1.1 `toRdf`. The library does not need Titanium and `jakarta.json` any more.
- **`SolidResourceTypes` holds the types that a read can give back.** Add a type of your own with
  `registerRdf` or `registerFile`. On Android this is optional; on iOS it is necessary. If you read a type
  of `sharing-model`, `contacts-model` or `tickets-model` without its manager, call `registerSharing`,
  `registerContacts` or `registerTickets` first.
- **Your app can have a data module of its own.** `datamodule` has the engine that contacts and tickets
  use. Its types need an opt-in, because they can change in each version.
- **Sharing works on a Community Solid Server that uses ACP.** The library now knows an access control
  resource by its suffix `.acr`, also when it is next to the document.
- **The private type index can have its link in the preferences file.** The specification of the type index wants
  it there, and SolidOS does this. Before, the library did not find this index and made a second one. The two
  apps then did not see the data of each other.
- **`CatalogRDF.removeEntry` is new.** It removes one entry from a catalog.
- **`encodeIri` is new.** It makes a text a legal address and does not need `java.net.URI`.

### Improvements

- **An app gets smaller.** The library does not bring JJWT and `org.json:json` any more, and it needs no
  R8 rule for them. The minified code of Solid Share has 0.2 MB less.
- **The sign-in through Solid Share fails with a typed error.** Without a usable Solid Share,
  `AuthorizeWithSolid` gives `SolidSignInResult.Failed`. Before, the start of the screen threw an exception.
- **`deleteNotification` tells why it failed.** It gives the answer of the server.
- **`SolidError.retryable` is `true` for the status codes 408 and 425.** The same request can succeed later.
- **The log tells when the message about a share did not arrive.** Before, only a failed `as:Update` was there.
- **The sign-in checks more.** It compares the provider in the redirect with the provider that it asked
  (RFC 9207), and it accepts an ID token only after its `nbf` time.
- **The provider can be on the device itself.** An address with `http` works for `localhost`, for a test
  with a server on your computer. Each other provider needs `https`.
- **The artifacts declare all types of their API.** For example, `client` brings the coroutines library,
  and `host` also brings DataStore. Before, an app without its own dependency did not compile.
- **The report of a sign-in names more steps.** The span `solid_auth_login` has the new stages
  `webid_profile` and `storage`, and it always ends.
- **The cancellation of a coroutine stops its request** when this is a read or the upload of a stream.
  A small write goes on to its end, because nobody knows whether the server already did it.
- **Each request has one form of its address**: escapes, a lower-case host, no default port, no `..`
  segment and no user name.
- **The library asks for Turtle first**, then for JSON-LD, N-Triples and N-Quads. An edit thus keeps a
  Turtle file as Turtle. The host still gives each RDF resource to its client apps as JSON-LD.
- **Remote JSON-LD contexts come through one safe loader.** It uses only `https`, sends no credentials,
  reads at most 1 MiB for each context and 16 contexts for each document, and keeps the last 32
  contexts in memory.

### Bug fixes

- **A file with a special character in its name opens on each server.** The server compares the address of
  a request with the address in the DPoP proof. The two were different for a name outside ASCII, and on a
  Community Solid Server also for a name with `,` `+` `&` `=` `;` `$` `@` or `:`. The server then refused
  the request with the status 401.
- **RSA keys work on a Community Solid Server.** The proof now names the algorithm of its key. The library
  also prefers RS256 to PS256, because this server refuses PS256 in a proof.
- **A provider that accepts only PS256 does not stop the app any more.** Before, the sign-in ended with a
  crash on Android.
- **A refresh cannot undo a sign-in or a sign-out.** Before, a refresh that was active at the same time
  could write the old session back.
- **A new refresh token stays in use when the device cannot write it.** Before, the library forgot it, and
  the user had to sign in again.
- **The cancellation of one caller does not stop the others.** More than one caller can wait for the same
  refresh. Before, all of them got a `CancellationException`.
- **A provider can ask for a nonce when the app exchanges the code.** Before, this sign-in failed.
- **An incomplete answer to the registration of the app gives an error.** Before, the sign-in waited
  without an end.
- **The keys of a sign-in that failed are gone from the device.** `removeAllProfiles` now deletes the keys
  too.
- **`submitAuthorizationResponse` gives `null` when nobody signed in.** Before, it could give an empty
  text.
- **The sign-out page works for an app without a Client ID Document.** The library did not tell the provider
  the address that closes this page, thus a Community Solid Server answered with HTTP 400. Use the redirect
  address of the sign-in for the sign-out too. This works after the next sign-in of the user.
- **`getTerminationSessionIntent` gives a text when the provider has no sign-out page.** Before, it threw
  a `NullPointerException`. A device without a browser also gives a text.
- **An ACL or ACR with a blank node stays correct.** The library wrote `<_:b0>`, which is an address,
  and not `_:b0`. It thus broke rules that another app wrote as `[ … ]`.
- **A new type index gets a correct address.** The library wrote `…//settings/privateTypeIndex` with two
  slashes into a profile that had no type index. A Community Solid Server refuses each signed request
  to such an address, thus contacts and tickets did not work on a new pod there. The library now also
  replaces a link that an older version wrote, when it leads nowhere.
- **The type index exists before the profile links to it.** An interrupted first run leaves no link
  without a document.
- **The documents of an extended profile stay apart.** Blank nodes with the same label in two documents
  are two different nodes.
- **`close()` of an RDF resource does nothing.** Before, it wrote the complete resource to a stream.
- **`solidCatching` does not catch a cancellation.** It looked for a class name that does not exist, thus
  a cancelled coroutine continued with a `SolidError.Cancelled` result.
- **A share and a revoke keep the access of other people.** Another app can write one rule for more than one
  person. With a new share for one of them, the library removed the complete rule. On a pod with ACP, it did this
  also at the end of a share. It now removes only this person from the rule.
- **A problem of the server does not remove the access of other people.** When a pod with ACP could not give its
  rules, for example with the status 503, the library started with an empty document and wrote it. With WAC, the
  same was true for the rules of the container above. Now the call fails, and the rules stay as they are.
- **The first ACL of a resource has the rules of the nearest container with an ACL.** Before, the library looked
  further up when this container had no rules for its members. It could thus give access to more people.
- **The end of a share keeps a policy that denies access.** On a pod with ACP, the library removed it. The person
  could then get access from a policy for all people.
- **A change of the access starts with the present rules.** The library could use rules from its cache that were
  up to 60 seconds old. On a server with weak ETags, it could thus undo a change of another app. With ACP, it now
  also tries again when another app changes the rules at the same time.
- **The list of shares on a pod with ACP agrees with the policies.** It now has the people from `acp:anyOf`. It
  no longer has denied modes, policies without a use, or names such as `acp:CreatorAgent`.
- **Without the right to change the access, a share fails with `Forbidden`.** Before, the error was `Unknown`.
- **SolidOS and this library see the same contacts.** In the people index of an address book, the library wrote
  the relation `vcard:inAddressBook` in the opposite direction, and it read only this form. It now reads both
  forms and writes both. When your app adds a contact, the older contacts of the address book get the new form too.
- **A WebID that SolidOS wrote stays a WebID.** SolidOS uses the class `vcard:WebID`, and this library uses
  `vcard:WebId`. Before, the library read it as an address of the home, and a change of the contact lost its
  class. A group also loses a member that SolidOS added with its WebID.
- **`delete` of a ticket or a contact keeps its neighbours.** Another app can put more than one ticket or
  contact into one container. The library then deleted this container with everything in it. It now deletes
  only the document and its attachment.
- **`putArtifact` keeps the files of tickets in one container apart.** An old ticket, or a ticket of another
  app, can be next to other tickets in one container. The library then wrote the original files and the
  pictures of all of them to the same addresses. The original file now has the name of its ticket, and such
  a ticket gets no pictures.
- **A change of a ticket that another person shared no longer fails.** The library saved the change, but then it
  also tried to change the list of the owner. Without the right to this list, the call failed. The library now
  changes a list only when the type index of the user names this list.
- **`listContainer` is one request, as its documentation says.** Before, it also sent a `HEAD` for each
  member, thus a folder with 500 files needed 501 requests. If your app needs `headMetadata`, use
  `enrichWithHead = true`.
- **`compactInbox` keeps an offer that came after an `Undo`.** Before, a new share of the same resource lost its
  message.
- **The copy of a container has no access rules of its source.** When a server lists the documents with the rules as
  members, the library copied them too. The rules in the copy then named the old addresses.
- **`getOwnerCatalog` finds the catalog of each person.** It uses the public profile of this person. Before, they had
  to be signed in on the same device, and in all other cases the list was empty.
- **Two devices can publish a catalog entry at the same time.** Before, one of the two entries could get lost.
- **A read of tickets or address books writes nothing to the pod.** For a user without a type index, the library
  made one and changed the profile. Now only the first ticket or address book does this.
- **A registration with more than one address is read completely.** Another app can put two address books into one
  registration of the type index. The library saw only the first one, and `delete` of one removed the other from
  the index too.
- **One broken contact does not hide the others.** `contacts.list` failed when an address book had an entry without a
  contact. It now leaves out this entry.
- **`delete` of a ticket or a contact fails when the pod does not answer.** Before, it continued, and the original
  file of a ticket could stay on the pod.
- **`NoInbox` is only for a person without an inbox.** Before, a pod that did not answer gave this error too.
  `ensureInbox` could then make a second inbox, and change the address in the profile.
- **A group with a missing name opens.** Before, a group or a member without a name gave a
  `NullPointerException`.
- **`move` and `rename` to the same address change nothing.** Before, they deleted the resource.
- **The copy of a container into itself is refused.** Before, it did not end.
- **An upload into a shared container works with each name.** A name outside ASCII, for example `é.txt`,
  made the request fail.
- **A slow listener gets each notification.** The WebSocket client lost messages when the app did not
  read them fast enough.
- **The library reads all `WWW-Authenticate` headers.** Before, only the last one counted, thus a server
  that offers more than one method could keep the library from a new try.

## [0.8.2] — unreleased

A security release for host apps. The check of app grants had faults, thus an app with a small grant
could reach other resources of the same pod. **Update the host app.** Each host with `host` 0.8.0 or 0.8.1
has these faults. There is no wire change, and an app with `client` does not need an update.

### Security

- **A grant on a resource no longer covers an address with `.` or `..` segments.** The check compared
  the text of the address. The HTTP client then removed the dots and sent the request to a resource
  outside the grant. `GrantTarget.Resource.covers` now refuses such an address, also when the dots are
  escaped (`%2e`).
- **A rename needs a grant for the old and for the new address.** The host checked only the old one, and
  the new name could be a path that leads out of the grant. `SolidResourceManager.rename` now accepts
  only a name: a path gives `SolidError.Malformed`.
- **The copy of a container needs a grant for the new container.** The host checked the address without
  the `/` at the end. A grant for one file thus allowed a new container with the same name. The same is
  true for a move.
- **A call to a data module needs a grant for each address in it.** The host checked only the module. An
  app with View on contacts could thus read each file of the pod with `getPhoto`, and an app with Edit
  could delete a container outside the module. A read now needs the level on the address, and a change
  needs the level on the container of the address. A grant on a module covers the containers of the
  module, thus the normal calls continue to work.
- **The data modules change only their own attachments.** `setPhoto` and `removePhoto` deleted the old
  photo at each address that the contact named. `putArtifact` wrote to each address that the ticket named.
  A resource outside the container of the contact or the ticket now stays as it is.

### Improvements

- **An app gets the real error when the pod does not answer.** To check a grant on a module, the host reads
  where the module lives. If this read fails, `ModuleRootResolver.rootContainers` now throws the error, and
  the app no longer gets "no permission" for a problem of the network.
- **`rootContainers` names the place of the module in each storage of the user**, not only in the first one.

### Bug fixes

- **`setPhoto` no longer overwrites a contact.** When the document of a contact had another name than
  `index.ttl`, the address of the photo was the address of the document. The photo then replaced the contact.

### Features

- **`IriUtils.sibling`** gives the address of a name in the container that holds a resource.

## [0.8.1] — 18th September 2026

A one-fix release: a host can read a granted app's name and icon again. The `api` consumer R8
rules also get narrower. No API or wire change, but **client apps must rebuild** to become
visible to the host.

### Bug fixes

- **A host can see the apps it granted.** Android 11 package visibility hid them. `client` declared
  `<queries>` for the host, and nothing pointed back, so `PackageManager.getApplicationInfo` was
  refused: the host could name a granted app by its package alone, drew no icon, and reported a live
  grant as uninstalled. Visibility earned from an interaction, such as the consent screen, is not
  kept, so updating or reinstalling either app brought the fault back. `client` now exports an inert
  `SolidClientMarkerService` carrying the new `SolidHostContract.ACTION_CLIENT_MARKER`, and `host`
  declares the matching `<queries>`. Both halves merge from the library; neither side edits its own
  manifest.

### Improvements

- Narrowed the `api` consumer R8 rules again: instead of pinning every `io.jsonwebtoken.impl`
  class and constructor (350 classes in a minified app), the rules now name only what jjwt
  resolves reflectively — the 19 `io.jsonwebtoken.impl` class names jjwt-api 0.13.0 carries as
  string literals (17 instantiated through `Classes.newInstance`, 2 invoked through
  `Classes.invokeStatic`), plus the two compression codecs that arrive through
  `META-INF/services`. Verified with an R8 full-mode build that signs and verifies
  ES256/RS256/PS256 tokens and round-trips a JWK. Revisit the list when jjwt is bumped.
- Dropped the `shared` CREATOR keep rule: AGP's default ProGuard files already keep `CREATOR` on
  every Parcelable, so the package-scoped copy was subsumed and changed nothing.
- Widened the `shared` name keep from `shared.model.**` to every Parcelable in the library
  namespace. A host envelopes each answer in a Bundle, which stamps the runtime class name, and the
  RDF codec types are Parcelable too; the rule keeps names only, so unused classes still shrink.

### Notes

- Apps built against 0.8.0 keep working, but stay unnamed in the host's list. Rebuilding is the fix.
- Read the label and icon whenever you draw them, not when the grant is made, so an app that
  rebrands in an update shows its new name at once.

## [0.8.0] — 15th September 2026

Solid Share becomes the host app, app grants gain a scope, and the Android Solid Services app is
retired at 0.7.2. Source- and wire-breaking: `client` 0.8.0 talks to Solid Share only, and an
app built against 0.7.x cannot talk to a 0.8.0 host.

**The Android Solid Services app stopped at 0.7.2.** That is its last release, and it works with
the 0.7.2 libraries only. From 0.8.0 the app that holds the accounts and hosts the services is
[Solid Share](https://solidshare.app). Users install Solid Share, sign in, and approve each app
again the first time it asks — grants do not carry across, because the old ones had no scope to
carry. The Client ID Document at `client.jsonld` stays hosted, so installed 0.7.2 apps keep
signing in.

### Migrating from 0.7

1. Bump `client` to 0.8.0 and tell your users to install Solid Share.
2. Raise your `compileSdk` to 37. The libraries are built against SDK 37, and their AAR metadata
   demands the same of anything that depends on them, so a lower value stops the build with
   *"requires libraries and applications that depend on it to compile against version 37 or
   later"*. `minSdk` stays 26, and `targetSdk` remains your own choice.
3. Check `Solid.isHostInstalled(context)` before launching sign-in; offer
   `Solid.hostInstallIntent(context)` when it is `false`.
4. Give `AuthorizeWithSolid` an `AccessRequest` naming the least your app needs — a level on the
   whole pod, on storage-relative paths, or on a data module. Without one the app asks for the
   whole pod at Edit; sharing and the inbox need Full access. Read what the user approved from
   `SolidSignInResult.Authorized.grant`.
5. `SolidSignInClient.getAccount` and `disconnectFromSolid` are `suspend` functions;
   `getAccount` returns the grant in `SolidSignInAccount.grant` (the `fullAccess` flag is gone)
   and `disconnectFromSolid` returns `Boolean`. `getInstance(context, hasInstalled…)` on the
   sign-in and resource clients is now `getInstance(context)`.
6. Treat `NotPermissionException` as "outside the granted scope": read the grant, explain, and ask
   again. Its message names what is held and what the call needs.
7. Nothing has to be collected before a call any more — every `client` call waits for its binding.

### Compatibility

| `client` | Host app | Works |
|---|---|---|
| ≤ 0.7.2 | Android Solid Services 0.7.2 | yes |
| ≤ 0.7.2 | Solid Share | no |
| 0.8.0 | Solid Share ≥ 0.5.0 | yes |
| 0.8.0 | Android Solid Services 0.7.2 | no — `SolidAppNotFoundException` |

### Removed

- **The Android Solid Services app module.** This repository publishes four libraries and builds
  no application; the host app lives in its own repository. Its Firebase wiring, signing config
  and APK/AAB release artifacts went with it, and the release workflow now publishes the library
  AARs only.

### Breaking changes

- **`SolidSignInClient.requestLogin` is deleted**, with `ExceptionsErrorCode.DRAW_OVERLAY_NOT_PERMITTED`,
  `SolidServicesDrawPermissionDeniedException`, `IpcEnvelope.ofLogin` and `Bundle.loginGranted`.
  The flow has answered with an error since the overlay permission went; launch
  `AuthorizeWithSolid` instead.
- **`IASSAuthenticatorService` loses `requestLogin` and gains `getAppGrant(webId, callback)`**,
  which answers with the calling app's `AppGrant` or nothing. Transaction numbering changes.
- **`SolidAuthorization.ACCOUNT_TYPE` moved to `SolidHostContract.ACCOUNT_TYPE`** and now names
  Solid Share's account type, `com.erfangholami.solidshare`.
- **`client` talks to Solid Share only.** It binds each service by intent action inside the
  `com.erfangholami.solidshare` package and never binds to the Android Solid Services app, which
  stopped at 0.7.2. A device with only the old app installed fails with
  `SolidAppNotFoundException` and a message that says so.
- **`SolidSignInClient.getAccount` and `disconnectFromSolid` are `suspend` functions.**
  `getAccount` answers with the grant the user approved (`SolidSignInAccount.grant`; the dead
  `fullAccess` flag is gone) and waits for the binding instead of throwing when it is not up yet;
  `disconnectFromSolid` returns `Boolean` and throws a typed `SolidException` on failure.
  `getInstance(context, hasInstalledAndroidSolidServices)` on the sign-in and resource clients is
  now `getInstance(context)`.
- **`SolidSignInResult.Authorized` carries the grant** next to the WebID.

### Features

- **`SolidHostContract`** (`shared.host`) — the host package name, the account type, and the six
  intent actions the SDK binds and launches through, so the host is free to name and move its
  service classes.
- **Scoped app grants** (`shared.model.grant`) — `AccessLevel` (View < Add < Edit < Full),
  `GrantTarget` (the whole pod, a resource with its subtree, or a data module), `GrantEntry`, and
  `AppGrant` with `levelOn` / `levelOnModule`; the `AccessRequest` an app sends to the consent
  screen names `RequestedTarget`s as storage-relative paths. `SolidAuthorization` carries the
  request in (`EXTRA_ACCESS_REQUEST`) and the approved grant out (`EXTRA_GRANT`).
  `DataModuleId` names the modules a grant can target.
- **A `host` library** (`com.erfangholami.androidsolidservices:host`) — everything an app needs to
  host the services other apps reach through `client`: the five AIDL binders
  (`AuthenticatorBinder`, `ResourceBinder`, `DataModulesBinder`, `SharingBinder`,
  `NotificationsBinder`), each guarded by a `ScopedAccessPolicy` over an `AppGrantStore`
  (`DataStoreAppGrantStore` persists grants as JSON under one Preferences key), the
  `AuthorizeProtocol` and `CallerIdentity` a consent screen builds on, a `HostService` base that
  owns the dispatch scope, and `HostSession` over the `Authenticator`. `VerbAccess` is the verb
  table in code. Every verb is guarded now, where the old host guarded only the resource service.
- **`rootContainers(webId)` on `SolidContactsDataModule` and `SolidTicketsDataModule`** — the
  containers a module occupies on a pod (each registered collection plus the allocation root), so
  a host can tell whether a resource belongs to a module the app was granted.
- **`AuthorizeWithSolid(request)`** — an `AccessRequest` says what the app needs (a level, the
  whole pod or storage-relative paths or data modules, and a reason); the consent screen starts
  from it, and the result carries what the user approved.
- **`Solid.isHostInstalled(context)`, `Solid.HOST_PACKAGE_NAME` and `Solid.hostInstallIntent(context)`**
  — check for the host before launching sign-in, and send the user to the store or to
  solidshare.app when it is missing. Every client call fails at once with
  `SolidAppNotFoundException` when no host is installed, instead of waiting out the bind timeout.
- **`SolidResourceManager.writableProfileDocument(webId)`** — the document a profile edit should
  be written to, which on a read-only WebID is not the WebID document.

### Security

- **The SDK checks the host's signing key, not only its package name.** Android will not let a
  second app claim `com.erfangholami.solidshare` while the real one is installed, but on a
  device where it is absent an app sideloaded under that name would have been bound to and
  handed the user's pod calls. `client` now compares the SHA-256 of the installed host's
  signing certificate against the digest it ships, and refuses a mismatch with a message that
  names the problem instead of reporting the host as missing. Verification is skipped when the
  calling app is itself a debug build, so a locally built host still works; that flag is read
  from the caller, which an attacker cannot set on somebody else's release build.

### Bug fixes

- **Inbox discovery on Inrupt.** Inrupt serves the WebID document read-only, so the inbox link
  could only live in the extended profile on the pod — a document private by default, which left
  every PodSpaces inbox undiscoverable: no share notification arrived, and every access request
  failed with `NoInbox`. `ensureInbox()` now makes the advertising document publicly readable
  (never the WebID document itself), and a sender that finds no inbox falls back to the
  conventional `{storage}inbox/` from the public `pim:storage`, reporting a refusal there as
  `NoInbox`.
- **Profile edits on Inrupt.** `updateProfile()` and `setAvatar()` patched the read-only WebID
  document. Both now write to `writableProfileDocument(webId)` — the editable document, picked by
  `WAC-Allow` and otherwise the linked profile on the user's storage — and an avatar uploaded
  beside a private profile is granted public read.
- **The account profile includes the extended profile.** The `WebId` held for a signed-in account
  now folds in the documents the WebID links through `foaf:isPrimaryTopicOf` / `rdfs:seeAlso`,
  read with the account's own credentials, so a name kept only there is no longer blank. Identity
  checks at sign-in still trust the WebID document alone.

### Documentation

- **An [upgrade guide](https://androidsolidservices.erfangholami.com/latest/project/upgrading/)** — the
  route to 0.8.0 from any older version, including the build requirements (`compileSdk` 37,
  `minSdk` 26) that the AAR metadata enforces, and the order to do the work in. The release notes
  stay the detail behind it.
- **Where a grant lives** is written down: on the device, in the host app, never on the pod. A
  grant therefore does not follow the user to a second device, and "no grant yet" is a normal
  first-run state on each one.
- New troubleshooting entries for the three failures a consumer meets first: a `compileSdk` below
  37, an annotation processor that cannot read Kotlin 2.3 metadata, and a host that holds the
  right package name but the wrong signing key.

### Tests

- **The instrumented suite exercises the real guard.** A service in the test APK's second
  process now hosts the production `ResourceBinder` behind the production `ScopedAccessPolicy`,
  so a refusal observed across the binder is the one Solid Share would give: a read passes
  under View, the same write is refused with a message naming both levels, and it passes once
  the grant reaches Edit. The hand-written fakes stay, because they record the arguments that
  crossed the wire and production code cannot.

## [0.7.2] — 12th September 2026

A one-fix release: Community Solid Server pods no longer break every second read.

### Bug fixes

- **A `304 Not Modified` that carries a `Content-Length` no longer fails the request.** Community
  Solid Server answers a conditional `GET` for a resource served in its stored format with a `304`
  plus the `Content-Length` of the full body and no body. OkHttp treats that as a truncated body and
  throws, which surfaced as "could not reach your pod" on every re-read of the share indexes on
  such servers (seen on `solid.redpencil.io`). The transport no longer reads a body on `304`, `204`
  or `HEAD` responses.

## [0.7.1] — 12th September 2026

A maintenance release driven by Solid Share's crash reports: a signed-out account no longer floods
telemetry, inbox notifications parse with no network, and `client` callers see an expired session
as `SolidNotLoggedInException`. Nothing changes on the wire or in the public API.

### Bug fixes

- **A request for an account with no valid session fails as `SolidError.NotAuthenticated`.** It
  used to trip the auth-header precondition, surface as an `IllegalArgumentException`, and reach
  the host's crash reporter as a non-fatal on every attempt. That made it the largest issue on
  Solid Share's Crashlytics, with one event per request for each signed-out account. The transport
  now returns the typed error and leaves a log breadcrumb only. A 401 whose forced refresh fails
  comes back as that 401 instead of looping into the same precondition.
- **Activity Streams notifications parse with no network.** The JSON-LD processor fetched the
  `https://www.w3.org/ns/activitystreams` context from `www.w3.org` on every parse, so reading an
  inbox failed offline or whenever that host was slow. The context now ships inside `Shared` and
  is served locally. Other remote contexts are fetched once and kept in an in-memory cache.
- **An expired session reaches `client` callers as `SolidNotLoggedInException`.** The IPC host
  mapped `NOT_AUTHENTICATED` to `UnknownException`; it now maps it to `SOLID_NOT_LOGGED_IN`, which
  is what the error reference promised.

### Notes

- A request for a WebID with no usable session now fails with `SolidError.NotAuthenticated`
  (code `NOT_AUTHENTICATED`) instead of `SolidError.Unknown` wrapping an `IllegalArgumentException`.
  Branch on the code, not on the message.

## [0.7.0] — 5th August 2026

The IPC contract is rewritten, contacts is reshaped around one immutable write model, and every
data module moves under a shared root. Source- and wire-breaking: the app and the SDK have to be
updated together.

### Breaking changes

- **Two AIDL callbacks replace twenty-two.** Every per-type callback interface
  (`IASSStringCallback`, `IASSBooleanCallback`, `IASSUnitCallback`, `IASSGivenShareCallback`, and
  the rest) is gone, replaced by `IASSParcelableCallback` and `IASSParcelableListCallback`
  carrying a `Bundle` envelope. **An app built against `client` 0.6.x cannot talk to this version
  of Android Solid Services, and an app built against 0.7.0 cannot talk to an older one** — the
  two must be updated as a pair.
- **Contacts is three role stores, and every call names its WebID.** `contacts.books`,
  `contacts.contacts` and `contacts.groups` replace the flat `createAddressBook` /
  `createNewContact` / `renameContact` / `addNewPhoneNumber` surface. `NewContact` and
  `FullContact` give way to `ContactData` — one immutable snapshot with full vCard 4.0 coverage,
  built with `contactData { }` and derived with `buildUpon { }` — and to `SolidContact`. Note that
  `ContactStore.update` has **replace** semantics: properties absent from the snapshot are
  removed, so derive from the stored one rather than building a fresh snapshot.
- **`SolidSignInClient.getAccount(webId)`** now takes the WebID it is asking about.
- **Data modules allocate under `{storage}datamodule/`.** Existing pods are *not* relocated:
  discovery follows the type-index registration, so an address book or wallet registered under the
  older root keeps working exactly where it is. Only fresh allocations use the new root.
- **`ExceptionsErrorCode` moved** from `shared.error` to `shared.result`.
- **`SettingTypeIndex` lost its address-book helpers** — `getAddressBooks`, `addAddressBook`,
  `containsAddressBook` and `removeAddressBook`. The collection toolkit owns that registration now.
- **`SharingManager.getShareDeepLink` changed signature.**

### Features

- **Share an entity, not a file.** A contact or a ticket can be shared as the thing it is: the
  grant covers the entity's whole container, so a receiver gets the document and its photo or
  artifact together. Share records and notifications now carry `resourceType` and `resourceName`,
  so a receiving app can say "Alice shared a contact" instead of showing a bare URI. Contacts are
  never shareable publicly — that is enforced at the contract level, not left to UI policy.
- **`purgeGivenShares(webId, resourceUri, includeDescendants, notifyReceivers)`** — withdraw every
  share under a subtree and remove its bookkeeping, so records stop outliving the resources they
  describe and pointing at URIs that no longer resolve.
- **`ShareableEntityStore`** — the seam a data module implements to become first-class in typed
  entity sharing, without the sharing engine learning anything about the module.
- **`SolidSession`** — the session contract `Authenticator` now implements, separating what a
  caller needs from how sessions are stored.
- **`SolidAccount.hasRefreshToken`** — distinguishes a session that can be refreshed from one that
  never could, so expiry can be surfaced as a state rather than a surprise failure.

### Improvements

- **One collection engine for every data module.** Container bootstrap, type-index registration,
  UUID allocation, index caching and attachment naming live once in `api/datamodule/core/` instead
  of being reimplemented per module.
- **The build enforces the layering.** Module dependency rules are checked rather than documented,
  with empty baselines so nothing pre-existing is grandfathered in.
- **`listContainer` stops re-HEADing children** the listing already described — one request per
  child saved on servers that enrich their listings, with `enrichWithHead` for those that do not.
- **Auth persistence and the HTTP transport have packages of their own**, and session, refresh
  policy and account state are real seams rather than internals of one class.
- **The Firebase Performance Gradle plugin is gone**, its SDK kept — the plugin's build-time
  instrumentation was doing nothing the code did not already do explicitly.
- **The documentation site is organised by capability.** One page per thing you can build,
  usage first with the pod-level detail folded away, `client` and `api` shown as linked tabs, and
  a published `llms.txt` for agents. Dependency versions are generated from the git tag, so they
  cannot drift again.

### Bug fixes

- **Sessions survive a JWKS outage, a pruned keystore, and having no refresh token** — each was
  previously indistinguishable from a revoked session, and cost the user a fresh sign-in.
- **A refresh that finishes inline no longer corrupts the in-flight map**, which could leave a
  session wedged until the process restarted.
- **A client's binder can no longer crash the provider.** A misbehaving or dying consumer took the
  host app down with it.
- **The profile store no longer blocks the main thread while it initialises.**
- **A partial address book reads as empty instead of crashing.** A book root missing its index
  links used to sink the whole listing.
- **Stale index rows are dropped** for resources the pod no longer has.

### Notes

- Pre-1.0: the SDK is source-breaking between minor versions and the IPC contract changes with it.
  Pin a version, and update the app and the libraries together.

## [0.6.1] — 1st August 2026

Sign-in no longer needs the overlay permission, Solid profiles become real Android accounts, and
several release-only defects are fixed.

### Features

- **Overlay-free sign-in** — `AuthorizeWithSolid`, an `ActivityResultContract` your app launches
  from its own foreground. The app no longer requests `SYSTEM_ALERT_WINDOW` at all, and the
  dialog that used to demand it on first launch is gone.
- **Android Accounts** — each signed-in WebID appears in Settings → Accounts. "Add account" there
  opens the app's sign-in and returns where it was invoked; removing an account signs the profile
  out. `ChooseSolidAccount` offers the system account chooser to apps that want it.
- **Add an account mid-sign-in** — the authorize dialog can hand off to login, and the new account
  appears in it on return.
- **PATCH on SPARQL-only servers** — a `text/n3` patch refused with 415 is restated as SPARQL
  Update and retried, so patching works on Inrupt ESS through the IPC surface.

### Improvements

- **No dangerous permissions.** `SYSTEM_ALERT_WINDOW` went with the overlay dialog, and the three
  account permissions were dropped: `GET_ACCOUNTS` belongs to Android's **Contacts** group, so the
  app looked like it wanted the user's contacts, while `AUTHENTICATE_ACCOUNTS` and
  `MANAGE_ACCOUNTS` have been deprecated since API 23 and 22. Accounts are read by type instead of
  from the device-wide list, which needs no permission for accounts the app authenticates. Only
  normal-level permissions remain.
- **Static client registration** — the app now identifies itself with a hosted Solid-OIDC
  [Client ID Document](https://androidsolidservices.erfangholami.com/client.jsonld) instead of
  registering dynamically with each provider. A dynamic registration expires — Inrupt discards
  them after 24 hours, and the refresh token dies with the registration, which is what forced a
  fresh sign-in roughly once a day. Existing sessions keep the registration they were created
  with; only new sign-ins use the hosted identity.
- **Versioning from the git tag** — `versionName`, `versionCode` and the Maven coordinates all
  derive from `vX.Y.Z`; releasing is tagging.
- **`client` gains a test suite** — 36 unit and 152 instrumented tests driving every SDK call
  across a real binder, with the instrumented suite running on an emulator in CI.
- **Workflows** — CI on pull requests and pushes to `dev`; a release-tagged push runs the release
  alone, whose gate already runs CI on the tag.

### Bug fixes

- **Metadata calls failed in release builds.** R8 renamed the parcelable models, and their names
  travel inside the parcel, so `head`, `headPublic`, `readContainer` and enriched `listContainer`
  raised `BadParcelableException` in every consumer.
- **A crash in the app hung the caller forever.** Throwables escaping the AIDL dispatchers killed
  the process, and a call parked on a callback was never resumed. Failures now arrive as typed
  errors, and a dead service is retried after a rebind.
- **Out-of-range enum values crashed the app** — any app could reach the exported sharing and
  notification services with an unknown mode or receiver kind.
- **Third-party apps could not build** — `Shared` exposed AppAuth, forcing consumers to declare an
  `appAuthRedirectScheme` placeholder for a flow they never run.
- **A provider address without `https://` crashed the app.** A bare domain or an `http://` address
  reached the OIDC library, which rejects both from a background thread the app cannot catch.
  Addresses are now completed to `https://` and refused with a message when they cannot be.
- **A login finishing after the main screen opened** left no system account until the next cold
  start.
- **The authorize dialog flashed a purple status bar** as it opened and closed.

### Notes

- **`SolidSignInClient.requestLogin` no longer works.** It drew its picker over the calling app
  from a background service, which Android allows only with the overlay permission the app has now
  dropped. It fails immediately with `SolidServicesDrawPermissionDeniedException` rather than
  leaving the caller waiting on a callback that cannot arrive. The method stays on the AIDL
  interface so installed apps keep their transaction numbering. Migrate to `AuthorizeWithSolid`.
- The account type changed from a placeholder to `com.erfangholami.androidsolidservices`. Android
  purges accounts of the old type on update and they are re-registered on first launch; sessions
  and pod data are untouched.

## [0.6.0] — 30th July 2026

Tickets, WebID profiles, streaming and live notifications, on a unified result type. Adds crash
reporting on the Play build and a Firebase-free build for F-Droid. **Source-breaking** for SDK
consumers (pre-1.0).

### Features

- **Tickets data module** — store passes and reservations on a pod, with full `.pkpass` parity
  (identity and web-service block, beacons, relevancy, colours, rich detail fields) and BCBP
  coverage. Pass images live in per-ticket sub-containers.
- **WebID profile API** — read a profile (merging linked documents), update name fields, set an
  avatar.
- **Live resource notifications** — `WebSocketChannel2023` changes exposed as a lifecycle-scoped
  `Flow`, alongside the existing inbox polling.
- **Streaming read/write with progress**, so large files no longer buffer in memory.
- **Full IPC parity** — the `client` SDK now reaches every `api` capability, including tickets,
  contacts, derived resource verbs and streaming.
- **Resource helpers** — `exists`, `ensureContainer` and `probeAccess` replace duplicated call sites.
- **Contacts** gain instant-messaging handles, vCard `GEO` and `LANG`.
- **Crash reporting and performance monitoring** on the Google Play build, via a `TelemetrySink`
  seam in `Shared`. The libraries take on no monitoring dependency and stay silent until a host app
  installs a sink. Network spans report the origin only, never pod paths.
- **A FOSS build flavour** with no Firebase or Play Services, so the app can ship to F-Droid.

### Improvements

- **One result type.** Every API returns `SolidResult<T>` with a typed `SolidError` (machine code,
  retryable), replacing six historical error idioms. **Breaking.**
- **String IRIs** replace `URI` across the public API. **Breaking.**
- **Lost-update protection** — contact, group and ticket edits use conditional `If-Match` writes with
  retry, falling back to weak ETags on servers like NSS.
- **Type-index registration** uses compare-and-swap instead of a blind write.
- Narrowed the `api` consumer R8 rules: jjwt's implementation tree keeps only what is reached
  reflectively instead of every member, so apps embedding `api` pin far less.
- Sharing and authentication split into focused collaborators; the facades shrink substantially.
- Pass colours cached on index rows, so the wallet list paints from a single GET.
- Build and tooling: Spotless/ktlint and detekt with baselines, CI on every PR gating releases, a
  published Dokka API reference, `targetSdk` 36, AGP and SDK 37, v3 signing. Drops `work-gcm` and
  protobuf.

### Bug fixes

- **Login** — restored the lowercase Solid-OIDC `webid` scope and ID-token claim, broken by a rename;
  303 redirects are now followed when resolving a WebID.
- **Sessions** — accounts issued no refresh token stay alive until their access token expires instead
  of being dropped on the first forced refresh. Expired sessions remain visible via
  `expiredProfilesFlow` rather than disappearing.
- **Sharing** — ACP grant/revoke fails fast instead of silently wiping co-shares; WAC surfaces
  inherited access.
- **Transport** — redirects re-sign DPoP per hop, PATCH negotiates its format, pod storage is
  discovered rather than assumed.
- Binary IPC corruption and empty non-RDF metadata; cancellation is no longer treated as retryable.

## [0.5.1] — 16th June 2026

### Improvements

- Ship consumer ProGuard rules with the libraries, so minified apps need no keep rules of their own.
- Add the app's own R8 rules.

## [0.5.0] — 16th June 2026

**Resource sharing** and a **Linked Data Notifications inbox**, on top of a
security-focused overhaul of the authentication layer and a clean-architecture refactor of the
`Shared`, `api`, and `client` libraries. **Source-breaking** for external SDK consumers (the project
is pre-1.0 and unstable).

### Features

#### Resource sharing

- New `SharingManager` (`api`), `Solid.getSharingClient()` (`client`), and `IASSharingService`
  (AIDL): share any pod resource or container with another WebID at a chosen level — **View** (Read),
  **Add** (append-only), or **Edit** (read/write) — and change the level or revoke it later,
  optionally notifying the receiver.
- Authorization works on both **Web Access Control (WAC)** and **Access Control Policy (ACP)** pods;
  the backend is auto-selected from the resource's advertised authorization links. A grant writes the
  full set of implied ACL modes (Add = Read + Append, Edit = Read + Write) and the index collapses
  them back to one logical mode per receiver.
- Make a resource **private** (owner-only) in a single call.
- **Add-only uploads**: `createInContainer(...)` lets a recipient with append access POST new files
  and folders into a shared container without read or write access to its other contents.
- **Share links** as `https://solidshare.app/s…` Android App Links, for inviting a receiver
  out-of-band.
- A catalog of given and received shares is persisted as an index on the pod for fast listing and can
  be rebuilt by walking the pod's own ACLs; a configurable exclude list keeps protocol paths
  (`/inbox`, `/profile/card`, the app's own storage) out of it.
- A typed `SharingException` hierarchy (no inbox, unauthorized/forbidden inbox, delivery failure,
  stale ACL, unsupported auth backend, …) surfaces precise failure causes.

#### Notifications & inbox (Linked Data Notifications)

- New `NotificationsManager` (`api`), `Solid.getNotificationsClient()` (`client`), and
  `IASSNotificationsService` (AIDL) implementing a full LDN loop over the user's inbox: an owner
  offers access — or a peer requests it — the notification lands in the target's inbox, and the
  recipient accepts or rejects, with a response notification sent back and the decision recorded.
- The inbox is auto-provisioned and advertised with **public append-but-not-read** access, as the
  notifications and access-control specs require.
- Cross-pod safe: notification senders are verified by reading their WebID profile **anonymously**, a
  profile-document URL is resolved to its real fragment WebID before granting, and a notification's
  declared mode is trusted when a cross-pod access probe is blocked.
- The transport is a generic Linked Data Notifications layer, decoupled from sharing so it can carry
  other notification types later.

#### Authentication

- **Solid-OIDC Client ID Document**: the app can authenticate with a stable, hosted `client_id`
  document instead of per-device dynamic registration — removing the forced re-login that happened
  when a provider garbage-collected an old registration.
- **Per-account DPoP keys**: each account now gets its own DPoP keypair in the Android Keystore
  instead of sharing one key across accounts.

#### Resources & contacts over IPC

- `head()` (metadata-only), `patch()`/`patchRaw()` (N3 Patch), and conditional `update(…, ifMatch)`
  (ETag optimistic concurrency) — added to the in-process `api` in 0.4.0 — are now exposed over IPC,
  so third-party apps reach them through `SolidResourceClient`.
- New **size, created-time, and modified-time** accessors on the resource models, derived from
  `Content-Length`/`Last-Modified` headers and `dcterms`/`stat` triples.
- The **contacts data module** is now wired end-to-end over the IPC service and `client` SDK.

### Improvements

#### Authentication hardening

- The persisted token/profile store is now **encrypted at rest** (AES-256-GCM under an Android
  Keystore key); pre-0.5.0 plaintext stores are migrated transparently on first read.
- A login is **rejected unless the token issuer is authorized by the WebID** (`solid:oidcIssuer`),
  and the **ID token returned by a refresh is re-validated** (signature, issuer, and that the WebID
  never changes mid-session).
- **Silent token refresh fixed** against servers that require a `DPoP-Nonce` on the token endpoint
  (e.g. Inrupt ESS): refresh runs through a DPoP-aware token request that reads the nonce and retries
  once on a `use_dpop_nonce` challenge ([RFC 9449](https://datatracker.ietf.org/doc/html/rfc9449)
  §8). Nonces are tracked **per origin** (§9), a **recoverable** failure (nonce, network, 5xx) no
  longer invalidates the session, and concurrent refreshes for one WebID are **coalesced** so a
  rotated refresh token isn't spent twice.
- Token/header/nonce plumbing (`getLastTokenResponse`, `getAuthHeaders`, `updateDPoPNonce`) is
  **removed from the public `Authenticator`** and moved to an internal session seam — consumers no
  longer handle access tokens or `Authorization`/`DPoP` headers, and AppAuth's `TokenResponse` no
  longer leaks through the public surface. `submitAuthorizationResponse` now takes the redirect
  `Intent` directly. **Source-breaking** (no known external caller).

#### Networking

- `SolidHttpClient` gained an **in-memory response cache** — per-account keyed, TTL freshness,
  ETag/Last-Modified revalidation, single-flight de-duplication of concurrent identical reads, and
  LRU eviction — with write-through invalidation, on by default. It eliminates the redundant repeat
  reads that dominated request time.

#### Library clean-architecture refactor (`Shared` / `api` / `client`)

- **Shared**: the catch-all `domain.*` package is replaced with intent-based packages (`model/`,
  `rdf/`, `http/`, `result/`, `error/`, `util/`, `vocab/`). The public API no longer exposes okhttp
  or titanium-json-ld types — resource models carry a plain `String` content-type and a
  `SolidHeaders` value type, and the JSON-LD codec is an internal `implementation` dependency. RDF
  quads cross the IPC boundary as structured `@Serializable` data instead of being re-serialised to
  JSON-LD per parcel. **Source-breaking** (`getHeaders()` returns `SolidHeaders`; the `MediaType`
  constructors are gone).
- **api**: organised by feature with `internal` implementations; removed the dead
  `SolidAccountResourceManager`; internalised the authorization backends; `jjwt-api`/titanium are no
  longer transitive; added test seams (injectable clock and `OkHttpClient`).
- **client**: extracted a shared `ServiceConnector` (removing ~660 lines of duplicated AIDL
  bind/callback boilerplate) with self-healing binding that re-binds on binder death; added the
  required Android 11+ `<queries>` manifest entry; **unified the error contract** so every client
  method throws `SolidException` (sealed) rather than returning `SolidNetworkResponse.Error`.
  **Source-breaking** for resource calls.

#### App

- The ASS app was restructured into data / domain / ui layers with use cases, and the login and
  sign-in flow reworked accordingly.

### Bug fixes

- Fixed adding received shares from notifications when a cross-pod access probe fails — the
  notification's declared mode is now trusted instead of dropping the share.
- Fixed **ACP** grants to write the implied ACL modes, matching WAC behaviour.
- 401 retry handling now distinguishes a DPoP-nonce rotation from an expired token, force-refreshes
  at most once per call, and never returns an expired or post-failed-refresh token to callers.

## [0.4.1] — 12th May 2026

Namespace migration. Source code, Maven coordinates, and Gradle module folders move under `com.erfangholami.androidsolidservices`. No source-level API changes.

### Maven coordinates

- `com.pondersource.solidandroidclient:solidandroidclient` → `com.erfangholami.androidsolidservices:client`
- `com.pondersource.solidandroidapi:solidandroidapi` → `com.erfangholami.androidsolidservices:api`
- `com.pondersource.shared:shared` → `com.erfangholami.androidsolidservices:shared`

### Kotlin packages

- `com.pondersource.androidsolidservices.*` → `com.erfangholami.androidsolidservices.*`
- `com.pondersource.solidandroidapi.*` → `com.erfangholami.androidsolidservices.api.*`
- `com.pondersource.solidandroidclient.*` → `com.erfangholami.androidsolidservices.client.*`
- `com.pondersource.shared.*` → `com.erfangholami.androidsolidservices.shared.*`

### Gradle modules

- `SolidAndroidApi/` → `api/`
- `SolidAndroidClient/` → `client/`

### App-level changes (ASS)

- `applicationId` is now `com.erfangholami.androidsolidservices`. Existing installs cannot auto-upgrade — users must uninstall the old build and install 0.4.1 fresh.
- AccountManager `accountType` changed accordingly. Existing accounts on user devices will be orphaned.
- `appAuthRedirectScheme` changed. Update any OAuth callback URIs registered with Solid identity providers.

### Sharing 
Add basic classes for sharing resources

---

## [0.4.0] — 3rd May 2026

### New API — `SolidResourceManager`

- `head(webid, uri)` — HTTP HEAD returns `SolidMetadata` (ETag, Content-Type, Content-Length, WAC-Allow, ACL link, Accept-Patch/Post/Put, Last-Modified, and more) without transferring the resource body. Useful for caching checks and permission discovery before a full read.
- `patch(webid, uri, patch)` / `patchRaw(webid, uri, n3Body)` — N3 Patch support for atomic partial updates to RDF resources. The typed overload accepts an `N3Patch` value; the raw overload accepts a pre-serialised `text/n3` string.
- `update()` now accepts `ifMatch` — pass the ETag from a prior `head` or `read` call for optimistic-concurrency protection (server returns 412 on version mismatch).
- `delete(webid, resourceUri: URI)` — delete a resource by URI directly, without reading it first.

### New Type — `N3Patch` (`com.erfangholami.androidsolidservices.shared.domain.crud`)

Type-safe DSL and diff-based factory for building Solid N3 Patch documents:

```kotlin
val patch = N3Patch.build {
    where(contactUri, VCARD.FN, variable = "oldName")
    deleteVar(contactUri, VCARD.FN, variable = "oldName")
    insertLiteral(contactUri, VCARD.FN, "Alice")
}

val patch = N3Patch.fromDiff(originalResource, modifiedResource)
```

### Authentication

- DPoP algorithm negotiation: the generator reads the server's `WWW-Authenticate` header and selects the best supported algorithm, improving compatibility with different pod servers.
- New `IdTokenVerifier` validates claims in received ID tokens.
- Fixed a race condition where token refresh conflicted with an in-flight DPoP nonce update.
- Fixed incorrect WebID extraction from the token response.
- Removed several crash points from the token exchange and session handling paths.

### Multi-account in `SolidAndroidClient`

Third-party apps must now pass the target WebID on resource and contacts calls. This enables correct IPC routing when the user has multiple Solid accounts active.

### Resource Operations

- ETag headers are now sent on PUT requests for optimistic concurrency.
- Resource URIs containing spaces or other special characters are now percent-encoded correctly.
- `delete` and `deleteContainer` paths unified; redundant network round-trips removed.

### Architecture

- Removed the Inrupt Java Client library; replaced with a custom `SolidHttpClient` (OkHttp-based). Significantly leaner dependency footprint.
- API Validator plugin added to all modules. The public API surface is tracked via `.api` files to prevent accidental binary-incompatible changes.
- All AIDL parcelable definitions consolidated in the `Shared` module.
- Release builds of the ASS app are now minified with ProGuard.
- Extended RDF vocabulary constants in the `Shared` module (`Solid`, `DC`, and others).

### Bug Fixes

- Fixed wrong Dublin Core namespace in the Contacts data module; old data is still readable.
- Fixed `ETag` header name casing.
- Fixed granted apps not persisting across process restarts.

### UI

- ASS now shows a dialog prompting users to grant the overlay draw permission when it is missing.
- Updated "Sign in with Solid" login screen.
- UI strings moved to Android string resources.

### Dependencies

- Updated several library versions across all modules.

---

## [0.3.1] — 14th April 2026

- Fix saving accounts bug.

---

## [0.3.0] — 13th April 2026

- Multi-account support — log in with multiple Solid accounts and switch between them from the Settings page.
- All resource and contacts data module methods are now Kotlin `suspend` functions.
- Resource operations return `SolidNetworkResponse<T>` (sealed: `Success`, `Error`, `Exception`); contacts operations return `DataModuleResult<T>`.
- New `SolidException` sealed class hierarchy with typed subclasses.
- Proper DPoP token support for all authenticated pod requests.
- Replaced Gson with `kotlinx.serialization`.
- Upgraded project JVM target from 11 to 17.
- Updated compile SDK from 35 to 36.
- GitHub Actions workflows for publishing libraries and the application.
- Implementation classes are now `internal`, exposing only the public SDK surface.

---

## [0.2.1] — 19th December 2024

- Remove SolidCommunity.net from the login provider list.
- Add app screenshots to documentation.

---

## [0.2.0] — 17th December 2024

- Full contacts management over IPC: create, read, rename, and delete address books, contacts, and groups stored on the pod.
- `Flow<Boolean>` connection state for all IPC services.
- Recursive deletion of LDP containers.
- Support for Solid type index registration (private and public).
- Apps can programmatically revoke their own access grant.
- Extracted common types into a standalone `Shared` library.
- Bug fixes: token saving on network error, app relogin flow, authentication edge cases.

---

## [0.1] — 20th March 2024

Initial public release.

- OpenID Connect login with DPoP via AppAuth.
- Resource CRUD on a Solid pod over IPC (AIDL).
- `SolidContainer` support for listing and navigating containers.
- `getWebId()` exposed as an IPC service.
- Permission dialog and access grant management in the ASS app.
- First version of the `SolidAndroidClient` library (renamed to `client` in v0.4.1).
