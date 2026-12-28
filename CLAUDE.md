# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Android Solid Services (ASS) is the Solid SDK for Android — published libraries, no app.
It provides single sign-in for the Solid ecosystem on Android: third-party apps authenticate and
reach Solid pod resources through inter-process communication (AIDL) with a host app that holds
the accounts, and several Solid accounts can be active at once.

**The host app is [Solid Share](https://solidshare.app), in its own repository.** This repository
built one too — the Android Solid Services app — until 0.7.2; it was removed at 0.8.0 and the
`host` library is what it left behind. `client` 0.8.0 binds to Solid Share only; a 0.7.2 app and
a 0.7.2 `client` still work together, and neither talks to 0.8.0.

**The library also works on iOS**: `api` and all modules below it are multiplatform. An iOS app signs in
itself; there is no `client` and no `host` for iOS. `docs/start/ios.md` is the page for its users.

## Build Commands

```sh
# Build the libraries
./gradlew assembleDebug
./gradlew assembleRelease

# Run unit tests (all modules)
./gradlew test

# Run unit tests for a single module
./gradlew :host:testDebugUnitTest
./gradlew :Shared:testAndroidHostTest         # a multiplatform module: the tests on the JVM
./gradlew :Shared:iosSimulatorArm64Test       # the same common tests on iOS; needs a Mac with Xcode
./gradlew :api:iosSimulatorArm64Test -PiosDevice="iPhone 16"   # a simulator that runs: with the Keychain tests

# Run a single test class or method
./gradlew :host:testDebugUnitTest --tests "com.erfangholami.androidsolidservices.host.SomeTest"
./gradlew :host:testDebugUnitTest --tests "com.erfangholami.androidsolidservices.host.SomeTest.methodName"

# Run Android instrumented tests (requires emulator/device)
./gradlew connectedAndroidTest

# Code style — Spotless/ktlint (formatting) + detekt (static analysis)
./gradlew spotlessCheck   # verify, as CI does
./gradlew spotlessApply   # auto-fix
./gradlew detekt          # pre-existing findings are suppressed per module in detekt-baseline.xml
./gradlew detektBaseline  # re-record the baseline after an intentional change

# RDF modules (Kotlin Multiplatform, pure Kotlin)
./gradlew :rdf-core:jvmTest :rdf-turtle:jvmTest :rdf-jsonld:jvmTest
./gradlew :rdf-turtle:iosSimulatorArm64Test   # needs a Mac with Xcode
./gradlew checkKotlinAbi    # the public API of each multiplatform module against <module>/api/
./gradlew updateKotlinAbi   # record an intentional change of that API

# API reference (Dokka) — all published libraries
./gradlew dokkaGeneratePublicationHtml   # -> build/dokka/html
./gradlew dokkaToDocs                    # -> docs/api/, where mkdocs.yml navigates; gitignored

# Public API surface of ipc, client and host — no guard. See "Public API stability" below.

# The iOS sample (ios-sample/): an app and its UI tests. docs/project/contributing.md has all commands,
# also those for a real iPhone and a real server.
xcodebuild -project ios-sample/SolidSample.xcodeproj -scheme SolidSample -destination 'platform=iOS Simulator,name=iPhone 16' build

# Clean build
./gradlew clean

# Publish libraries to Maven Local (how a consumer tries an unreleased version)
./gradlew publishToMavenLocal -PassVersion=0.8.0
```

Requires JBR v17.0.9 or JDK 17. Set `JAVA_HOME` accordingly if builds fail.

## Module Architecture

Eight published Gradle modules with a layered dependency chain:

```
host   (host-side SDK: the AIDL binders, access policy, grant store)
 ├── api    (direct Solid server interaction; multiplatform)
 │    └── Shared
 └── ipc
client (IPC client library for third-party apps)
 └── ipc    (AIDL definitions, the Bundle envelope, the host contract)
      └── Shared
Shared (common types, resource models, vocabularies; multiplatform)
 ├── rdf-turtle  (Turtle, N-Triples, N-Quads)  ─┐
 ├── rdf-jsonld  (JSON-LD 1.1)                 ─┤
 └── rdf-core    (RdfQuad, the RdfFormat port) ◄┘
```

Each of these modules is published to Maven Central; there is no Android application module.
`ios-sample` is not published: it is the framework and the Xcode project of the iOS sample.

**The project moved to Kotlin Multiplatform.** `KMP_MIGRATION.md` is the plan and the status. Read it
before a change that adds an Android or JVM type to code that can be common.

### rdf-core, rdf-turtle, rdf-jsonld

Kotlin Multiplatform modules (JVM and iOS) in pure Kotlin. They know nothing of the other modules.

- `rdf-core` has `RdfQuad`, `Iri` (RFC 3986) and the port: `RdfFormat` with `RdfReader`/`RdfWriter`, and
  the ordered set `RdfFormats`. It has no parser.
- `rdf-turtle` and `rdf-jsonld` are adapters. `SolidRdf` in `Shared` is the only file that names them.
  `LayeringTest` checks this.
- **Do not add an RDF library to `Shared` or `api`.** Write a module that implements `RdfFormat`, and run
  the shared contract `RdfFormatContract` (`rdf-core/src/formatContract/kotlin`) in its tests.
- **An error message must never show data of the document.** Host apps report exceptions to a crash
  service, and a pod has private data. Name the line and the column.
- The W3C test suites are in the test resources. They run in the normal test tasks.

### Shared (`com.erfangholami.androidsolidservices.shared`)

Common data types and RDF helpers shared across all modules. A Kotlin Multiplatform module with the
targets Android, `iosArm64` and `iosSimulatorArm64`. Most code is in `src/commonMain/kotlin`; it must
not use an Android or a JVM type.
- **Parcels in common code.** A data class uses `@CommonParcelize` and `CommonParcelable`
  (`shared.parcel`), which are `@Parcelize` and `Parcelable` on Android and nothing on iOS. The
  resource models are open classes: they implement `CodecParcelable`, and `ParcelCodecs` in
  `androidMain` has their parcel layout. Each class keeps a `CREATOR` of its own.
- **Streams in common code.** `shared.io.InputStream` and `shared.io.IOException` are type aliases of
  the `java.io` types on Android.
- **Addresses.** Use `IriUtils`, `encodeIri` and `Iri` (`rdf-core`), never `java.net.URI`.
- Tests: `commonTest` for pure code (it also runs on iOS), `androidHostTest` for a test that needs
  Robolectric, a parcel or a `java.*` type. A test name in `commonTest` must not have `.`, `,`, `(` or
  another character that a Kotlin/Native name cannot have.

Organized by intent (the old catch-all `domain/` package was removed):
- **`model/`** — parcelable DTOs + enums: `model/resource` (`Resource`, `RDFResource`, `SolidRDFResource`/
  `SolidNonRDFResource`/`SolidContainer`, `SolidMetadata`), `model/sharing` (`GivenShare`,
  `ReceivedShare`, `ShareMode`, …), `model/contacts` (`AddressBook`, `Contact`, `Group`),
  `model/access`, `model/profile`, `model/typeindex`, `model/grant` (`AccessLevel`,
  `GrantTarget`, `GrantEntry`, `AppGrant`, `AccessRequest`, `RequestedTarget`),
  `model/datamodule` (`DataModuleId`).
- **`rdf/`** — `SolidRdf` (the installed RDF syntaxes) and the mappings between a model and its quads:
  `rdf/contacts`, `rdf/sharing`, `rdf/patch` (`N3Patch`).
- **`http/`** (`SolidNetworkResponse`, `HTTPConstants`, header extensions), **`result/`**
  (`DataModuleResult`), **`error/`** (`ExceptionsErrorCode`), **`util/`**.
- **`telemetry/`** — the monitoring seam: `Telemetry` facade + `TelemetrySink`/`TelemetrySpan`/
  `TelemetryNetworkSpan`. No-op until a host app calls `Telemetry.install(...)`, so the published
  libraries carry **no** monitoring dependency. Keep it that way: never add Firebase (or any other
  backend) to any module — instrument against this interface and let the host app bridge it.
- **`vocab/`** — RDF vocabulary constants (LDP, VCARD, ACL, OWL, DC, Solid, etc.).
- `explicitApi()` is enabled — public declarations specify visibility and explicit return types.
- **Dependency boundary:** the public API exposes only plain types — resource models carry a
  `String` content-type and a `shared.http.SolidHeaders` value type (never okhttp `Headers`). The
  only RDF types in the API are those of `rdf-core` (`RdfQuad`, `RdfFormats`); `rdf-turtle` and
  `rdf-jsonld` are `implementation` dependencies, and `okhttp` is not a `Shared` dependency at all.
  Keep it this way:
  don't put okhttp types in any public `Shared` signature.

### ipc (packages of `com.erfangholami.androidsolidservices.shared`)

Android library with the contract between `client` and `host`. It came out of `Shared` because the
multiplatform plugin has no AIDL support. The packages stayed the same: they are in the interface
descriptors, and an app with an older `client` uses these.

- All AIDL files: the service interfaces (`IASS*Service`), the generic callbacks at the `shared` root,
  and one parcelable `.aidl` for each model that crosses the border.
- `shared.ipc.IpcEnvelope` — the `Bundle` that carries each result.
- `shared.host.SolidHostContract` — the host package name, the account type and the intent actions
  `client` binds and launches through. Both sides of the IPC seam read it, so neither hard-codes a
  class name.
- `ParcelGoldenTest` compares each parcelable with the bytes that release 0.8.1 wrote.

### api (`com.erfangholami.androidsolidservices.api`)

Library for direct Solid server communication. Published to Maven Central as
`com.erfangholami.androidsolidservices:api`. A Kotlin Multiplatform module with the targets Android,
`iosArm64` and `iosSimulatorArm64`; most code is in `src/commonMain/kotlin`. Strict `explicitApi()` mode.
Organized by feature (`auth`, `resource`, `sharing`, `notifications`, `datamodule`, `access`, `transport`):
each feature's public interface lives in the feature package, and its implementation under
`<feature>/implementation/` marked `internal`.

- **Accounts** - `SolidSession` (credentials for a request) ← `SolidAccounts` (accounts, active user,
  sign-out; common code) ← `Authenticator`, one interface for each platform with the sign-in in a browser.
  A manager takes a `SolidSession`, and shared code of an app takes a `SolidAccounts`.
- **Sign-in** - common code in `auth/implementation/`: `SignIn` (the steps), `OidcClient` (provider
  document, registration, tokens), `OidcMessages` (the messages; their stored form is the JSON of AppAuth),
  `IdTokenVerifier`, `TokenRefreshCoordinator` with `RefreshPolicy`, `SessionState`, `ProfileManager`.
  Supports a Solid-OIDC **Client ID Document** (`clientId`) as an alternative to dynamic registration;
  makes a **DPoP key for each account**; compares the issuer with the WebID (`solid:oidcIssuer`).
- **Ports of the sign-in** - `ProofKeyStore` (Android Keystore; Secure Enclave or Keychain),
  `SessionStore` (`DataStoreSessionStore` with `KeystoreCipher`; `KeychainSessionStore`), and on iOS
  `SignInBrowser` (`ASWebAuthenticationSession`). Android opens the browser through AppAuth's activities.
- **Transport** - `SolidHttpClient` → `HttpExchange` (credentials, nonce, `401`, redirects) →
  `HttpEngine`, the port: `OkHttpEngine` on Android, `UrlSessionEngine` on iOS. `Addresses.kt` gives each
  request one form of its address, and the DPoP proof the form that a server expects.
  `SolidResponseCache` is in memory (TTL + ETag/Last-Modified revalidation, single-flight,
  write-invalidation; on by default).
- `SolidResourceManager`/`SolidResourceManagerImplementation` - CRUD on Solid resources: `read`/
  `create`/`update`/`delete` plus `head` (metadata-only), `patch` (N3 Patch, typed DSL or raw
  `text/n3`), `update(…, ifMatch = etag)` for optimistic concurrency, and `createInContainer` (POST a
  new member — lets an add-only recipient upload into a shared container)
- `SolidContactsDataModule`/`SolidContactsDataModuleImplementation` - Contacts data module
- `SharingManager`/`SharingManagerImplementation` - resource sharing (WAC + ACP via internal
  `AccessBackend`/`WacBackend`/`AcpBackend`): create/update/revoke shares, given/received indexes,
  `makePrivate`, catalog, share links (`https://solidshare.app/s…`); profile-driven via `SharingProfile`
- `NotificationsManager`/`NotificationsManagerImplementation` - Linked Data Notifications inbox layer
  behind sharing (offers/requests/accept/reject, `ensureInbox`); pull-only, profile-driven via
  `ShareNotificationProfile`
- **A public suspend function must not throw on iOS**: an exception that leaves it ends the app. Return a
  `SolidResult.Failure`. A cancellation is the only exception.
- Tests: `commonTest` runs on the JVM and on iOS (`FakeProvider` is an OpenID provider, `LocalServer` a
  small HTTP server); `androidHostTest` for Robolectric and AppAuth; `iosTest` for the Keychain.

### client (`com.erfangholami.androidsolidservices.client`)

IPC client library for third-party apps. Published to Maven Central as
`com.erfangholami.androidsolidservices:client`. Strict `explicitApi()` mode.

- `Solid` - Entry point: `Solid.getSignInClient()`, `Solid.getResourceClient()`,
  `Solid.getContactsDataModule()`, `Solid.getTicketsDataModule()`, `Solid.getSharingClient()`,
  `Solid.getNotificationsClient()`, plus `isHostInstalled`/`hostInstallIntent`/`HOST_PACKAGE_NAME`
- Binds to the host's services **by intent action** (`SolidHostContract.ACTION_*`) inside the Solid
  Share package, through a shared self-healing `ServiceConnector`; `HostResolver` decides which
  package that is and makes a missing host fail at once with `SolidAppNotFoundException` instead of
  a bind timeout. Every call waits for its own binding, so nothing has to be collected first; each
  client still exposes a connection-state `Flow<Boolean>` for UI
- `AuthorizeWithSolid(request)` carries an `AccessRequest` to the consent screen and returns the
  approved `AppGrant` in `SolidSignInResult.Authorized`
- `SolidResourceClient` proxies `head`/`patch`/`update(ifMatch)` over IPC too (since 0.5.0)
- All resource/contacts/sharing/notifications methods are `suspend` functions, take the target
  `webid: String` (for multi-account routing), and throw `SolidException` (sealed) on failure
- Contains a small Compose surface for the access-grant dialog rendered in third-party app processes

### host (`com.erfangholami.androidsolidservices.host`)

Host-side library, new in 0.8.0. Everything an app needs to serve `client` callers. Published as
`com.erfangholami.androidsolidservices:host`. Strict `explicitApi()` mode.

- `HostService` — `Service` base owning a `SupervisorJob` dispatch scope and installing
  `CallerAttribution`; a host subclasses it once per service action and returns a binder
- **Five binders** — `AuthenticatorBinder`, `ResourceBinder`, `DataModulesBinder`,
  `SharingBinder`, `NotificationsBinder`. Each wraps the matching `api` manager and passes every
  verb through an `AccessGuard` first
- **Access** (`access/`) — `AccessPolicy`/`AccessCheck`/`VerbTarget`/`Requirement`, the
  `ScopedAccessPolicy` that reads the caller's `AppGrant`, `VerbAccess` (the verb table in code:
  READ=VIEW, APPEND=ADD, WRITE=EDIT, SHARE=FULL, inbox read/write/send), and `ModuleRootResolver`
  (`DataModuleRootResolver` + a caching wrapper) that maps a data module to its pod containers
- **Grants** (`grant/`) — `AppGrantStore` with `DataStoreAppGrantStore`: the grants are one JSON
  list under a single Preferences key, and a corrupt value reads as empty rather than throwing
- **Consent** (`authorize/`) — `AuthorizeProtocol` (request in, grant/cancel/error out) and
  `CallerIdentity` (the launching package, its label and icon), which a host's consent Activity
  builds its UI on
- `HostSession`/`AuthenticatorHostSession` — session state over the `api` `Authenticator`
- **Dispatch** (`dispatch/`) — `AidlDispatch` binder-thread helpers (each taking a gate),
  `AidlCodecs`, and the public `CallerAttribution`

## Key Technical Details

- **IPC mechanism**: Android AIDL for cross-app communication. All AIDL files live in
  `ipc/src/main/aidl/com/erfangholami/androidsolidservices/shared/` and define the service
  contracts (`IASS*Service`) plus the parcelable types and one-way callback interfaces
  (`IASS*Callback`). Services are discovered by the intent actions in
  `SolidHostContract`, never by class name.
- **App grants**: every IPC verb is checked in `host` against the caller's `AppGrant` — a set of
  `(target, level)` entries where the target is the whole pod, a resource (covering its subtree)
  or a data module, and the level is `VIEW < ADD < EDIT < FULL`. A target never covers an address
  with `.` or `..` segments, because the HTTP client removes them after the check. A verb with two
  addresses (`rename`, `copy`, `move`) needs a grant for both. A refusal is
  `NOT_PERMISSION` with a message naming what is held and what the call needs. `VerbAccess` and
  the binder tests are the source of truth; `docs/build/app-access.md` is its documentation.
- **Auth flow**: OpenID Connect with DPoP (Demonstration of Proof-of-Possession) tokens. All steps are
  code of `api` and the same on both platforms; `net.openid:appauth` only opens the browser on Android.
  DPoP algorithm: ES256 first, RS before PS. Nonces are **per origin**. Optional Solid-OIDC Client ID
  Document; per-account DPoP keys. On Android the token store is encrypted at rest (AES-256-GCM via
  Android Keystore, `KeystoreCipher`); on iOS it is in the Keychain (`AfterFirstUnlockThisDeviceOnly`).
- **Multi-account**: Every IPC method takes the user's `webid` as the first argument so the app can
  route the request to the correct active session.
- **Response types**: `api` returns `SolidResult<T>` (sealed: `Success`, `Failure` with a typed
  `SolidError`). `client` translates errors to its `SolidException` sealed hierarchy.
- **Solid protocol / RDF handling**: custom `SolidHttpClient` for HTTP. All RDF text
  goes through `SolidRdf.formats` (Turtle first, then JSON-LD, N-Triples, N-Quads); an edit keeps the
  syntax of the server. `RdfDocumentLoader` in `api` loads remote JSON-LD contexts; no parser uses the
  network. The IPC border in `host` always gives JSON-LD (`AidlCodecs.asJsonLd`), so that every
  published `client` understands the answer. Other serialization uses `kotlinx.serialization`.
- **Compatibility tests**: `ParcelGoldenTest` (`ipc`) and `StoredSessionGoldenTest` (`api`) compare
  with files that release 0.8.1 wrote. Never record them again: they prove that a new version
  understands an old client app and an old login. Class names of parcelables, the order of their fields
  and the AIDL descriptors are wire format.
- **Live test**: `SolidServerTest` (`api`) needs `-DsolidServers=…`, and it runs on both platforms. See
  `docs/project/contributing.md`. Run it for each change of the sign-in, the HTTP code or the RDF code:
  the unit tests cannot know what a real server refuses.
- **Min SDK**: 26, Target SDK: 36, Compile SDK: 37. JVM target 17 across all modules.
- **Monitoring**: none in this repository. The libraries instrument against `shared.telemetry`,
  which is a no-op until a host app installs a sink; Solid Share installs a Firebase one in its
  Play build. Network spans report the request **origin only** (pod paths identify the user).
  Full rationale in `docs/build/telemetry.md`.
- **Public API stability**: the multiplatform modules (`Shared`, `api` and the RDF modules) have a guard
  (`checkKotlinAbi`). **`ipc`, `client` and `host` are unguarded.**
  `kotlinx-binary-compatibility-validator` was
  removed because it registers no tasks under AGP 9 — it hooks on the standalone
  `org.jetbrains.kotlin.android` plugin, which AGP 9 replaces with `KotlinBaseApiPlugin` and
  refuses to let you apply ("no longer required for Kotlin support since AGP 9.0"). KGP's own
  ABI validation (`abiValidation`, Kotlin 2.2+) is blocked by the same gap: its
  `finalizeAndroidVariant()` needs a `KotlinTarget` that AGP-driven Kotlin never registers, so
  `variants` stays empty and the dumps come out empty regardless of `binariesSource`. Nothing
  currently prevents an accidental breaking change to `client`/`host`.
  A working bridge exists and was verified, but was deliberately **not** taken: setting
  `android.builtInKotlin=false` **and** `android.newDsl=false` in `gradle.properties`, applying
  `id("org.jetbrains.kotlin.android")` (versionless — `alias()` clashes with the KGP that AGP
  already puts on the classpath) in every module, and restoring BCV does produce correct
  Kotlin-aware dumps. It was rejected because all three pieces are deprecated and removed in
  AGP 10, and `newDsl=false` reverts the whole build to the legacy DSL. The multiplatform modules use the
  guard of the Kotlin plugin.
- **Library publishing**: Vanniktech Maven Publish plugin, targeting Sonatype Central Portal.
  The version is **derived from the git tag** in the root `build.gradle.kts` (`git describe`):
  on tag `vX.Y.Z` all Maven coordinates read `X.Y.Z` — releasing is tagging, nothing is
  edited by hand except the CHANGELOG (which the release workflow's `versions` gate requires, and
  which greps for `## [X.Y.Z]`, so an `[Unreleased]` heading must be renamed before tagging).
  Between tags the name carries the describe suffix. `-PassVersion=X.Y.Z` overrides for builders
  without git, and is how an unreleased version reaches a consumer's `mavenLocal`.

## History notes worth knowing

- **Solid Share becomes the host (0.8.0, September 2026)**: the `app` module and its Firebase
  wiring were deleted, the `host` library was added, and app grants gained a scope
  (`AccessLevel` × `GrantTarget`) checked on every verb. `client` binds by intent action inside
  the `com.erfangholami.solidshare` package and never to the old app. Source- and wire-breaking;
  the Android Solid Services app is frozen at 0.7.2 with the 0.7.2 libraries.
- **Sharing + notifications + auth hardening (0.5.0, June 2026)**: added the resource-sharing engine
  (`SharingManager`, WAC + ACP) and the Linked Data Notifications inbox (`NotificationsManager`), each
  with an AIDL service and `client` SDK; hardened auth (Client ID Document, per-account DPoP keys,
  encrypted token store, per-origin nonce, issuer + ID-token validation, nonce-aware refresh); added
  the in-memory `SolidResponseCache`; and finished the Shared/api/client clean-architecture refactor
  (intent-based `Shared` packages, `SolidHeaders` boundary, `client` `ServiceConnector` + unified
  `SolidException`). Source-breaking for external SDK consumers (pre-1.0).
- **Namespace migration (0.4.1, May 2026)**: every package, Gradle module folder, Maven coordinate,
  and the app's `applicationId` moved from `com.pondersource.*` to `com.erfangholami.*`. When
  reading older commits, branches, or external code, expect the old prefixes. Existing installs of
  the old `applicationId` cannot auto-upgrade.
- **HTTP client swap (0.4.0)**: the Inrupt Java Client was removed in favor of the in-tree
  `SolidHttpClient`. Any guidance referencing `com.inrupt.client.*` is stale.