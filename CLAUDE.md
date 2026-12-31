# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project overview

**Solid Services** is a set of Kotlin libraries for [Solid](https://solidproject.org/) pods, for Android and iOS. The
repository has only libraries and no app. Each module is an artifact of its own on Maven Central, in the group
`com.erfangholami.solidservices`.

There are two ways to a pod:

- **Through Solid Share** (Android). An app uses `client`. It talks over AIDL to [Solid Share](https://solidshare.app),
  which holds the accounts. Solid Share is in its own repository, and it uses the module `host`.
- **Direct to the pod** (Android and iOS). An app signs the user in with `auth`, and uses `resources`, `sharing`,
  `contacts`, `tickets` and the others itself. There is no `client` and no `host` for iOS.

Until version 0.8, the name was Android Solid Services (ASS), with the modules `client`, `api`, `host` and `shared` in the
group `com.erfangholami.androidsolidservices`. `docs/project/upgrading.md` has the new place of each class.

`KMP_MIGRATION.md` is the plan and the record of the move to Kotlin Multiplatform, to iOS and to the small modules.

## Build commands

```sh
./gradlew assemble                 # all modules; on a Mac also the frameworks of the iOS sample
./gradlew test                     # all tests that run on this computer

# One module, one class
./gradlew :sharing:testAndroidHostTest          # a module for Android and iOS: its tests on the JVM
./gradlew :sharing:iosSimulatorArm64Test        # the same common tests on iOS; needs a Mac with Xcode
./gradlew :host:testDebugUnitTest               # a module only for Android
./gradlew :rdf-turtle:jvmTest                   # an RDF module
./gradlew :host:testDebugUnitTest --tests "com.erfangholami.solidservices.host.SomeTest.methodName"
./gradlew :auth:iosSimulatorArm64Test -PiosDevice="iPhone 16"   # a simulator that runs: with the Keychain tests
./gradlew connectedAndroidTest                  # needs a phone or an emulator

# Quality gates, as in CI
./gradlew spotlessApply            # the format; spotlessCheck only verifies
./gradlew detekt                   # old findings are in detekt-baseline.xml of each module
./gradlew lint
./gradlew checkKotlinAbi           # the public API of each multiplatform module against <module>/api/
./gradlew updateKotlinAbi          # record an intentional change of that API

# Documentation
./gradlew dokkaGeneratePublicationHtml   # the API reference -> build/dokka/html
./gradlew dokkaToDocs                    # the same into docs/api/, for mkdocs; not in git
./gradlew docsIncludes                   # the version of CHANGELOG.md into docs/_includes/; in git

# Try an unreleased version in an app
./gradlew publishToMavenLocal -PlibraryVersion=1.1.0-SNAPSHOT

# The iOS sample; docs/project/contributing.md has all commands, also for a real iPhone and a real server
xcodebuild -project ios-sample/SolidSample.xcodeproj -scheme SolidSample -destination 'platform=iOS Simulator,name=iPhone 16' build
```

The build needs JDK 17. Set `JAVA_HOME` if it fails.

## Modules

The folder, the Gradle project and the artifact have the same name. The package is the group plus the name:
`contacts-model` has `com.erfangholami.solidservices.contacts.model`.

```
host ─► auth, resources, sharing, contacts, tickets, ipc               Android: serves other apps
client ─► ipc ─► core, sharing-model, contacts-model, tickets-model    Android: uses Solid Share
compose                                                                Android: the button "Sign in with Solid"

contacts, tickets ─► datamodule ─► resources                           kinds of data, each with its own -model
sharing ─► notifications ─► resources                                  shares and their messages
resources, auth ─► http ─► core                                        the pod
sharing-model, contacts-model, tickets-model ─► core                   types without a request
core ─► rdf-core (and rdf-turtle, rdf-jsonld as defaults)              RDF in pure Kotlin
bom                                                                    the versions of all modules
```

| Module | What is in it |
|---|---|
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | `RdfQuad`, `Iri`, the port `RdfFormat`; the parsers and writers. Targets: JVM and iOS. They know nothing about Solid |
| `core` | resources (`core.resource`), `SolidResult` and `SolidError` (`core.result`), access modes, profile, vocabularies, telemetry, and the types that replace Java types in common code |
| `http` | `SolidSession`, and `http.implementation`: `SolidHttpClient` → `HttpExchange` → `HttpEngine`, `SolidResponseCache`, `RdfDocumentLoader` |
| `auth` | `Authenticator`, `SolidAccounts`, and the complete Solid-OIDC client in `auth.implementation` |
| `resources` | `SolidResourceManager`; also access control (`WacBackend`, `AcpBackend`), `TypeIndexResolver`, `StorageDiscovery`, `ConditionalUpdate` |
| `notifications` | `NotificationTransport`: the inbox (LDN) and WebSocketChannel2023 |
| `sharing` | `SharingManager`, and `NotificationsManager` in `sharing.notifications` |
| `datamodule` | the engine for a kind of data: `CollectionSpec`, `EntityCollection`, `ShareableEntityStore` |
| `contacts`, `tickets` | `SolidContactsDataModule`, `SolidTicketsDataModule` |
| `ipc` | the AIDL files, `IpcEnvelope`, `SolidHostContract`, and the grants (`ipc.grant`) |
| `client` | `Solid` and its clients, `AuthorizeWithSolid`, `SolidException` |
| `host` | `HostService`, five binders, `AccessGuard`, `AppGrantStore`, `AuthorizeProtocol` |
| `testing`, `ios-sample` | not published: fakes, `LocalServer` and `LayeringTest`; the sample app |

### Rules

`LayeringTest` in `testing` checks most of these rules. `docs/project/architecture.md` explains them.

- **A module depends only on the modules of its row in the table `LAYERS`.** A new module needs a row there.
- **Two modules never share a package.**
- **Common code uses no Android and no Java type.** Use `core.io.InputStream`, `core.parcel.CommonParcelize`,
  `core.concurrent.Lock`, `ResourceClass`, and `Iri`, `IriUtils` or `encodeIri` in place of `java.net.URI`.
- **What is public in a package `implementation` or `internal` has the annotation `@InternalSolidApi`.** The compiler
  refuses it in an app.
- **Only `SolidRdf.kt` names the RDF parsers**, and only the engines name an HTTP library. To replace a parser, write
  a module that implements `RdfFormat`, and run `RdfFormatContract` (`rdf-core/src/formatContract/kotlin`) in its tests.
- **An error message never shows data of a document.** Apps send errors to a crash service, and a pod has private data.
  Name the line and the column.
- **A public suspend function does not throw on iOS.** An exception that leaves it ends the app. Return a
  `SolidResult.Failure`. A cancellation is the only exception.
- **The main code has no comments, except KDoc on public declarations.**
- **No monitoring library in any module.** The code reports to `core.telemetry`, which does nothing until an app installs
  a `TelemetrySink`. A network span has only the origin of a request, because the path of a pod names the user.
- `explicitApi()` is on in each module.

### Build logic

The included build `build-logic` has the convention plugins. The build file of a module has only its plugins, its
description and its dependencies.

| Plugin | For |
|---|---|
| `solidservices.multiplatform` | Android, `iosArm64` and `iosSimulatorArm64` |
| `solidservices.parcelize` | the same, with parcels on Android: `core` and the `-model` modules |
| `solidservices.rdf` | JVM and iOS |
| `solidservices.android` | only Android |
| `solidservices.publication` | an artifact on Maven Central, with KDoc and the API guard |

To add a module: make the folder, add it to `settings.gradle.kts`, and add its row in `LAYERS`. The BOM, the API reference
and the workflows find it on their own. For a new kind of data, start with `docs/project/adding-a-data-module.md`.

## Names that must not change

These names are on the phones of users, or go from one app to another app:

- **Parcels.** The class name of a parcelable, the order of its fields, and the AIDL descriptors are a wire format.
  `ParcelGoldenTest` (`ipc`) compares them with `parcels-1.0.0.txt`. Never record this file again.
- **Sessions.** `StoredSessionGoldenTest` (`auth`) reads a file that release 0.8.1 wrote. Never record it again. The
  file names of the stores, the Keystore aliases (`ass_profile_store`, `AndroidSolidServicesApiKeyGenAlias…`) and the
  aliases of the DPoP keys stay, although they have the old name.
- **Grants.** The preferences key `ass.host.app_grants` and the serial names `pod`, `resource` and `module` stay.
- **Telemetry.** The event names `solid_auth_*` and `solid.auth.*` stay. Dashboards use them.

## Key technical details

- **App grants.** `host` checks each call against the `AppGrant` of the caller. A grant has pairs of a target and a level.
  The targets are the pod, a resource with all below it, and a data module. The levels are `VIEW < ADD < EDIT < FULL`. A
  target never covers an address with `.` or `..` segments, because the HTTP client removes them after the check. A call
  with two addresses (`rename`, `copy`, `move`) needs a grant for both. Each call on a document with access rules
  (`IriUtils.isAccessRules`, for example `.acl`) needs `FULL`. A refusal is `NOT_PERMISSION`. `VerbAccess` and the tests of
  the binders are the source of truth, and `docs/build/app-access.md` describes it.
- **`client` and the host.** `client` binds by the intent actions in `SolidHostContract`, and only in the package of Solid
  Share. It checks the signing key of this package. A missing host gives `SolidAppNotFoundException`, and an old one
  `SolidAppOutdatedException`.
- **Sign-in.** All steps are common code in `auth`: `SignIn`, `OidcClient`, `IdTokenVerifier`, `TokenRefreshCoordinator`.
  AppAuth only opens the browser on Android. The DPoP algorithm is ES256 first, and RS before PS. Nonces are per origin,
  and each account has a DPoP key of its own. The stored form of a session is the JSON of AppAuth.
- **Ports of the sign-in.** `ProofKeyStore` (Android Keystore; Secure Enclave or Keychain), `SessionStore`
  (`DataStoreSessionStore`; `KeychainSessionStore`), and on iOS `SignInBrowser`.
- **Addresses.** `addressOf` in `http` gives each request one form of its address. The library API takes and gives plain
  `String` addresses, and `SolidResourceManager` encodes them itself.
- **RDF.** An edit keeps the syntax of the server. A new document is JSON-LD. `host` always gives JSON-LD to `client`. No
  parser uses the network: `RdfDocumentLoader` loads the contexts.
- **Results.** The direct way returns `SolidResult<T>` with a typed `SolidError`. `client` throws a `SolidException`.
- **Writes are safe.** `ConditionalUpdate` reads, changes and writes with `If-Match`, and starts again when another app
  changed the document.
- **A list does not hide a failure that can pass.** An app takes "empty" for "deleted", and then it deletes its copy. Use
  `getOrNullIfMissing` or `isFinalAnswer`, and not `getOrNull`. Only one message of the inbox can fail alone.
- **A link in a document is not a reason to change a resource.** Another person or app can write the link. Before a change or a
  delete, use `isPartOfEntity` in a data module, and `pathInside` for the members of a container.
- **Versions.** `minSdk` 26, `compileSdk` 37, JVM 17, iOS 15, Kotlin 2.4.

## Tests

- `commonTest` runs on the JVM and on iOS. A test name there must not have `.`, `,`, `(` or another character that a
  Kotlin/Native name cannot have. `androidHostTest` is for Robolectric, parcels and `java.*`.
- **Live test:** `SolidServerTest` in `auth` needs `-DsolidServers=http://localhost:3055/,…`. Run it for each change of the
  sign-in, the HTTP code, the access code or the RDF code. The unit tests cannot know what a real server refuses.
  `docs/project/contributing.md` shows how to start a server.
- The tests of `client` on a device run the real binders of `host` in a process of their own.
- The W3C test suites for RDF are in the test resources, and run in the normal test tasks.
- **`checkKotlinAbi` guards only the multiplatform modules.** `ipc`, `client`, `host` and `compose` have no guard: AGP 9
  registers no Kotlin target that the ABI validation of Kotlin can read. The way around it needs `android.newDsl=false`,
  which AGP 10 removes. Look at the public API of these four by hand.

## Releases

The version comes from the git tag (`git describe`), thus a release is a tag `vX.Y.Z`. No build file has the version.
`-PlibraryVersion=X.Y.Z` replaces it. The release workflow looks for the heading `## [X.Y.Z]` in `CHANGELOG.md`. Section 13
of `KMP_MIGRATION.md` has the steps before a release.

From 1.0.0 on, the library follows Semantic Versioning. Declarations with `@InternalSolidApi` are not a part of the promise.

## Documentation

`docs/` is the site (MkDocs Material, with `mike` for the versions). `.github/workflows/docs.yml` publishes it.

- The tabs have exactly these labels: `Through Solid Share` and `Direct to the pod`. A reader who selects one sees it on
  all pages.
- Do not write a version into a page. Use the files in `docs/_includes`, which the task `docsIncludes` writes.
- The code on the page "Add a data module" comes from the test `Bookmarks.kt` in `datamodule`.
- A change of the public API needs a line in `CHANGELOG.md`, and in `docs/project/upgrading.md` when an app must change.

## History notes worth knowing

- **1.0.0 (December 2026):** the name Solid Services, 19 small modules, iOS, own RDF and sign-in code. New names in the
  wire format, thus `client` and Solid Share must both have 1.0.0.
- **0.8.0 (September 2026):** Solid Share became the host. The app of this repository ended with 0.7.2. App grants got a
  scope.
- **0.4.1 (May 2026):** all names changed from `com.pondersource.*` to `com.erfangholami.*`.
- **0.4.0:** the in-tree HTTP client replaced the Inrupt Java client. Text about `com.inrupt.client.*` is old.
