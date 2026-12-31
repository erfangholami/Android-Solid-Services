# Kotlin Multiplatform migration — library plan

This document is the plan that makes Android Solid Services a Kotlin Multiplatform (KMP) library for
Android and iOS, and the record of the work. Since phase 7, the library has the name **Solid Services** and
one module for each part. This is an internal working document. It is not part of the published site in
`docs/`.

The plan for the Solid Share app is in the app repository, in `documents/KMP_MIGRATION.md`.

## 1. Goal and rules

### Goal

- One library gives the same Solid features to Android apps and to iOS apps.
- Each part that we may want to change later is behind a small interface. The RDF part (Turtle and
  JSON-LD) is the first of these parts.
- An app takes only the parts that it needs. Each part is an artifact of its own (phase 7).
- The sessions and the grants on the phones of the users stay valid.

### Rules that no phase may break

1. **Sessions stay alive.** An update of an app must not sign out a user. The profile store
   (`profiles.json`), its key alias (`ass_profile_store`) and the DPoP key aliases stay the same.
2. **The IPC wire format changes only on purpose.** A `Bundle` writes the class name of each parcelable.
   Phases 0 to 6 kept each name, each order of the parcel fields and each AIDL descriptor. Phase 7 changed the
   names one time, together with the version 1.0.0. From then on, they stay the same.
3. **The Maven coordinates change only on purpose.** Phases 0 to 6 kept them. Phase 7 changed them one time.
4. **Each phase is releasable on Android.** We do not keep a long branch that cannot ship.
5. **No behaviour change without a test.** Each phase starts from green tests and ends with green tests.
6. **No `@Deprecated` shims before 1.0.** We change the API directly and write the change in `CHANGELOG.md`
   and `docs/project/upgrading.md`. From 1.0.0 on, the library follows Semantic Versioning.

## 2. Status

| Phase | Content | State |
|---|---|---|
| 0 | Safety net: golden parcels, golden sessions, blank-node fix | **done** (2026-12-27) |
| 1 | RDF modules: `rdf-core`, `rdf-turtle`, `rdf-jsonld` | **done** (2026-12-27) |
| 2 | `Shared` becomes multiplatform, new module `ipc` | **done** (2026-12-27) |
| 3 | HTTP behind a port, `api` becomes multiplatform | **done** (2026-12-27) |
| 4 | Sign-in core in common code | **done** (2026-12-28) |
| 5 | iOS adapters and a sample | **done** (2026-12-28); two checks need your accounts, see section 10 |
| 6 | CI, publication and documentation | **done** in the repository, see section 11 |
| 7 | The name Solid Services, small modules, the site for 1.0.0 | **done** (2026-12-28), see section 12 |

Nothing is published yet. Section 13 has the steps of a release.

Sections 5 to 11 are the record of their phases. They have the names from before phase 7:

| Name in sections 5 to 11 | Since phase 7 |
|---|---|
| `Shared` | `core`, `sharing-model`, `contacts-model`, `tickets-model` |
| `api` | `http`, `auth`, `resources`, `notifications`, `sharing`, `datamodule`, `contacts`, `tickets` |
| `client` | `client`, `compose` |
| `ipc`, `host`, `rdf-core`, `rdf-turtle`, `rdf-jsonld` | the same names |

## 3. Facts that the plan uses

We tested these facts with a scratch project on 2026-12-27. They are not assumptions.

| Fact | Result |
|---|---|
| Kotlin 2.4.21, AGP 9.3.1 and Gradle 9.6.1 with `com.android.kotlin.multiplatform.library` | builds Android and iOS targets |
| Common `Parcelize` with the `additionalAnnotation` option | works; the plugin must come after the Android plugin |
| Hand-written parcel code through `expect`/`actual` | works; each class keeps its own static `CREATOR` field |
| AIDL in a module of its own that uses the common models | works; the KMP plugin itself has no AIDL support |
| An app with Kotlin 2.3.21 and AGP 9.4.0 that uses the published KMP artifact | compiles; also with an own subclass that overrides `writeToParcel` |
| Consumer R8 rules in the KMP plugin | in the AAR when `consumerKeepRules.publish = true` |
| `abiValidation` of the Kotlin plugin | works for KMP modules, for the JVM API and for the klib API |
| `com.vanniktech.maven.publish` 0.36.0 | publishes all targets |

Four limits of the KMP plugin change our build files:

- There is only one variant. There are no `debug` and `release` build types.
- There is no `BuildConfig`. The value `KEY_GENERATOR_ALIAS` becomes a constant with the same text.
- There is no lint report. The plugin `com.android.lint` adds the task `lintAndroidMain`.
- There is no task with the name `test`. The root build file adds one, so that `./gradlew test` runs all
  modules.

### Size of the work

| Module | Files | Lines | Already portable | JVM calls only |
|---|---|---|---|---|
| `Shared` | 105 | 10,982 | 61 files, 5,522 lines | 3 files, 1,462 lines |
| `api` | 90 | 14,264 | 29 files, 2,331 lines | 10 files, 944 lines |
| `client` | 19 | 2,600 | stays Android-only | — |
| `host` | 19 | 2,065 | stays Android-only | — |

The public API of version 0.8.1 has few platform types. This is the full list:

- `Resource.getEntity(): InputStream` and the constructors of `NonRDFResource`
- `StreamingResource.stream()`, `SolidResourceManager.writeStream(openSource: () -> InputStream)`
- `SolidResourceManager.read(…, clazz: Class<T>)` and the other verbs with `Class<T>`
- `Authenticator.getInstance(Context)` and its three methods with `Intent`
- `encodeUri`, `encodeUriString`, `IriUtils.toUriOrNull` (`java.net.URI`)
- `InputStream.toPlainString()`, `N3Patch.toInputStream()`
- the `Parcel` constructors and the `CREATOR` fields of the resource models

## 4. Target architecture

### Modules

`docs/project/architecture.md` has the picture of the layers and the rules between them.
`docs/reference/modules.md` has the list of all artifacts.

| Modules | Targets |
|---|---|
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | `jvm`, `iosArm64`, `iosSimulatorArm64` |
| `core`, `sharing-model`, `contacts-model`, `tickets-model` | `android`, `iosArm64`, `iosSimulatorArm64` |
| `http`, `auth`, `resources`, `notifications`, `sharing`, `datamodule`, `contacts`, `tickets` | the same |
| `ipc`, `client`, `host`, `compose` | Android |
| `bom` | a Gradle platform with the versions of all modules |

The RDF modules have a `jvm` target and no `android` target. An Android app can use a `jvm` artifact, and
the tests start fast.

### The replaceable parts (ports)

A port is an interface in common code. An adapter is one implementation. The common code never names an
adapter, except in one wiring file for each port. An architecture test checks this rule.

| Port | Module | Android adapter | iOS adapter | How to replace it |
|---|---|---|---|---|
| `RdfFormat` | `rdf-core` | `TurtleFormat`, `NTriplesFormat`, `NQuadsFormat`, `JsonLdFormat` | the same | `SolidRdf.install(…)` |
| `HttpEngine` | `http` | `OkHttpEngine` | `UrlSessionEngine` | change `createHttpEngine()` in the platform code |
| `ProofKeyStore` | `auth` | `KeystoreProofKeys` | `KeychainProofKeys` | change the wiring in `AuthenticatorImplementation` |
| `SessionStore` | `auth` | `DataStoreSessionStore` | `KeychainSessionStore` | the same |
| the browser | `auth` | the activities of AppAuth | `WebAuthenticationBrowser` | the same |
| `TelemetrySink` | `core` | installed by the app | installed by the app | `Telemetry.install(…)` |

The four ports of `http` and `auth` are internal. The library can thus change them without a break of an app.
To make one of them public, make its types public and add a parameter to `getInstance`.

### How to replace the RDF part

`rdf-core` has the types that all other modules use. It has no parser.

```kotlin
public interface RdfFormat {
    public val mediaTypes: List<String>
    public val reader: RdfReader?
    public val writer: RdfWriter?
}

public fun interface RdfReader {
    public fun read(document: String, options: RdfReadOptions): List<RdfQuad>
}

public fun interface RdfWriter {
    public fun write(quads: List<RdfQuad>, options: RdfWriteOptions): String
}
```

`RdfFormats` is an ordered, immutable set of formats. It finds the reader and the writer for a media type,
and it makes the `Accept` header. The order of the formats is the order of preference.

`SolidRdf` in `core` holds the active set, in the same way as `Telemetry` holds the active sink:

```kotlin
SolidRdf.install(SolidRdf.defaults + MyTurtleFormat())
```

The `+` operator replaces each format that has a media type in common with the new format. Thus there are
three ways to change the RDF part:

1. **Replace a format in one app.** Implement `RdfFormat` and call `SolidRdf.install`.
2. **Replace a format for all users.** Change the one file `SolidRdf.kt` in `core`, and the dependency in its
   build file.
3. **Add a format**, for example TriG or RDF/XML. Add a module that depends only on `rdf-core`.

The test fixture `RdfFormatContract` in `rdf-core` tests any format against the rules of the port. A new
library runs this fixture to prove that it can take the place of the old one.

## 5. Phase 0 — Safety net

**Goal:** a mistake in a later phase makes a test fail.

1. Write golden parcel tests. For each parcelable type, write one full instance and one minimal instance
   to a `Parcel`, and store the bytes from version 0.8.1 as test data.
2. Write a golden session test. Store one `profiles.json` text (synthetic tokens) that 0.8.1 wrote.
3. Fix the blank-node defect in `api/access/NTriples.kt`. The writer writes `<_:b0>` (an IRI) and not
   `_:b0` (a blank node). `WacBackend.writeAcl` and `AcpBackend.writeAcr` use this writer. An ACL with a
   blank node, for example an `acl:Authorization` that another app wrote as `[ … ]`, thus becomes
   invalid when the library saves it.
4. Update Kotlin from 2.4.10 to 2.4.21.

**Done when:** the golden tests pass on the unchanged models, and an ACL with a blank node stays correct
after a write.

### Result

- `ParcelGoldenTest` compares each parcelable type with the bytes in `Shared/src/test/resources/ipc/parcels-0.8.1.txt`.
- `StoredSessionGoldenTest` compares the stored sessions with `api/src/androidHostTest/resources/auth/profiles-0.8.1.json`.
- Do not record these files again. They are the proof that a new version understands the old one.
- `NTriples.kt` is gone. The ACL and ACR code writes with the N-Triples format of `rdf-turtle`.

## 6. Phase 1 — RDF modules

**Goal:** the library reads and writes Turtle, N-Triples, N-Quads and JSON-LD with its own pure Kotlin
code. Titanium and `jakarta.json` leave the runtime.

### Steps

1. Create `rdf-core`:
   - Move `RdfQuad` into it. Keep its full class name, so that no import changes.
   - Add `RdfFormat`, `RdfReader`, `RdfWriter`, `RdfFormats`, the options and the exceptions.
   - Add `Iri`: parse, resolve (RFC 3986, section 5) and origin. Phases 2 and 3 use it to replace
     `java.net.URI`.
2. Create `rdf-turtle`:
   - Write a reader for the full Turtle 1.1 grammar, and a writer with prefixes.
   - Write the N-Triples and N-Quads reader and writer.
   - Accept illegal characters in an IRI by default, because some pods write them. The strict mode is
     for the W3C test suite.
3. Create `rdf-jsonld`:
   - Implement the JSON-LD 1.1 algorithms: context processing, expansion, node map and conversion to RDF.
   - Write JSON-LD with inline prefixes. Do not implement framing.
   - Bundle the Activity Streams context and the Solid Notifications context as Kotlin constants.
   - Do not load remote contexts in the reader. The reader reports the missing address, and the HTTP
     layer in `api` loads it and calls the reader again.
4. Connect the modules:
   - Add `SolidRdf` to `Shared`.
   - `RDFResource.getEntity()` selects the writer from `getContentType()`. Today it always writes JSON-LD.
   - `SolidResourceParser` selects the reader from the media type of the response.
   - `SolidHttpClient` and `WebIdResolver` take the `Accept` header from `SolidRdf`.
   - `WebId.writeToString` always writes JSON-LD. Thus the stored profile does not depend on the server.
   - The host binder keeps `application/ld+json` as the media type of the RDF resources that it returns.
     An app with `client` 0.8.x expects this value.
5. Remove Titanium, `jakarta.json` and their R8 rule. Keep Titanium as a test dependency of `rdf-jsonld`.

### Accept header

The new header prefers Turtle:

```
text/turtle, application/ld+json;q=0.9, application/n-triples;q=0.8, application/n-quads;q=0.7
```

The Solid Protocol tells a server to answer with Turtle or JSON-LD for each RDF document. Turtle has two
advantages. The server does not convert its data, and an edit does not change a Turtle file into JSON-LD.
To go back to JSON-LD first, change the order of the formats in `SolidRdf.kt`.

### Gates

- All W3C Turtle 1.1 tests pass in strict mode.
- All W3C N-Triples and N-Quads tests pass in strict mode.
- All W3C JSON-LD 1.1 `toRdf` tests pass, except a written list of the options that we do not support.
- A differential test gives the same graph as Titanium for our own documents.
- The common tests pass on the JVM and on the iOS simulator.
- All existing tests of `Shared`, `api`, `client` and `host` pass.

### Result

| Check | Result |
|---|---|
| W3C Turtle 1.1, N-Triples, N-Quads (strict mode) | 313, 70 and 87 tests pass |
| W3C JSON-LD 1.1 `toRdf` | 448 of 468 tests pass; the other 20 need options that we do not have (`expandContext`, `produceGeneralizedRdf`, JSON-LD 1.0 mode) |
| Comparison with Titanium | the same graphs; the differences are defects of Titanium (text direction, `#te123`, `#tli12`) |
| JVM and iOS simulator | the same tests pass on both |
| Community Solid Server 7.3.1, with WAC and with ACP | 11 live tests pass on each |

The Turtle reader is our own code, written from the W3C grammar. No other library is in it.

These rules came from the work. A new format must obey them, and `RdfFormatContract` tests most of them:

- **An error message never shows data of the document.** The app sends error reports to Crashlytics, and
  a pod has private data. The message names the line and the column.
- **A text with a language has the datatype `xsd:string`** in the quad. The writers use only the language.
- **Each reader limits its depth.** An iOS thread has a stack of 512 KB. The limits are 128 levels for
  Turtle, 64 levels for JSON, and 16 contexts inside one another. The worst case needs about 300 KB.
- **A relative address without a base** stays relative in Turtle. JSON-LD leaves the statement out.

`RdfDocumentLoader` in `api` loads the remote contexts of JSON-LD. One limit is known: after a redirect,
a relative address in a context resolves against the first address and not against the last one.

The live tests are in `SolidServerTest`. They run only when a server is named. See
`docs/project/contributing.md`. They also found three old defects. These are the type
index address with two slashes, the choice between WAC and ACP, and the order of the first writes. The changelog has them.

One old limit stays open. `InboxReader` must know the owner of the document before it accepts a share notification.
The server can name the owner, or the profile of the sender can have a `pim:storage` link. A pod with the default
settings of the Community Solid Server has neither. The receiver then does not see the notification.

## 7. Phase 2 — `Shared` becomes multiplatform

**Goal:** the models, the vocabularies and the RDF codecs compile for iOS.

### Steps

1. Create the Android module `ipc`. Move the AIDL files, `IpcEnvelope` and `SolidHostContract` into it.
   The AIDL packages stay the same, thus the interface descriptors stay the same.
2. Change `Shared` to the KMP plugin. Move `src/main/java` to `src/commonMain/kotlin`, and the tests to
   `src/androidHostTest/kotlin` or `src/commonTest/kotlin`.
3. Replace the Android and JVM types in common code:

| Today | Common code |
|---|---|
| `@Parcelize … : Parcelable` (20 files) | `@CommonParcelize … : CommonParcelable`, with `additionalAnnotation` |
| `@IgnoredOnParcel` | an `@OptionalExpectation` annotation |
| hand-written `writeToParcel` and `CREATOR` (9 files) | `ParcelCodec` in `androidMain`, one `CREATOR` line for each class |
| `InputStream` and `IOException` in `Resource` and `NonRDFResource` | `shared.io.InputStream` and `shared.io.IOException`: type aliases of the `java.io` types on Android, small classes on iOS |
| `java.net.URI` | `Iri` from `rdf-core`, `encodeIri` and `IriUtils` |
| `java.time` | `kotlin.time.Instant` |
| `java.util.UUID` | `kotlin.uuid.Uuid` |
| `String.format`, `Charsets`, `toByteArray` | common functions |
| `synchronized`, `ConcurrentHashMap` | `Lock` and `SharedMap` (`expect`/`actual` lock) |
| `android.util.Log` | `PlatformLog` (`expect`/`actual`) |

### Gates

- The golden parcel tests from phase 0 pass without a change of the test data.
- The AAR has the same public classes. The API dump shows only the changes in this document.
- The RDF codec tests (contacts, tickets, sharing) pass on the iOS simulator.
- `client` and `host` compile, and all their tests pass.

### Result

| Check | Result |
|---|---|
| Golden parcels of 0.8.1 | 14 tests pass; the test data did not change |
| Public API before and after | `api`, `client` and `host` are identical; `Shared` has only the changes below |
| Tests of `Shared` | 218 on the JVM, and 203 of them also on the iOS simulator |
| Old and new address code with 300,099 texts | the same decision as `java.net.URI` about each text |
| Community Solid Server 7.3.1, with WAC and with ACP | 11 live tests pass on each |
| Solid Share against a snapshot | compiles without a change, 267 tests pass, R8 keeps each parcel name and `CREATOR` |

Changes of the public API of `Shared`:

- New: `encodeIri`, `IriUtils.sibling`, the packages `shared.parcel` and `shared.io`.
- Gone: the constructors with a `Parcel`, `IriUtils.toUriOrNull`.
- `encodeUri` and `encodeUriString` with `java.net.URI` stayed until phase 3, which removed them.

`Resource.getEntity(): InputStream` stayed. A new type for a body would break each app that reads a file,
and a type alias costs nothing on Android.

The work found a fault in the check of app grants, in the released versions 0.8.0 and 0.8.1. It is in the
changelog under "Security".

## 8. Phase 3 — HTTP behind a port

**Goal:** the resource, sharing, contacts, tickets and notification engines run on iOS.

### Steps

1. Add the helpers to `Shared` that common code needs: `PlatformLog`, `Lock`, `SharedMap`,
   `SingleInstance`, `ResourceClass`, `SolidResourceTypes`, `encodeQueryValue` and `decodeEscapesOrNull`.
2. Change `api` to the KMP plugin. Keep all code in `androidMain` first, and run all tests.
3. Add the port in `api/transport`:

```kotlin
internal interface HttpEngine {
    suspend fun execute(request: HttpRequest): SolidRawResponse
    suspend fun open(request: HttpRequest): HttpStream
    fun webSocket(url: String, headers: List<Pair<String, String>>): Flow<String>
}
```

   The engine sends one request. It does not follow a redirect, does not retry and does not cache. These
   functions stay in `SolidHttpClient`, because each new request needs a new DPoP proof.
4. Move the OkHttp code to `OkHttpEngine` in `androidMain`. The settings stay the same: no automatic
   redirect, and no reuse of connections for the token endpoint.
5. Replace `okhttp3.Headers` with `SolidHeaders`, and `org.json` with `kotlinx.serialization`.
6. Let the managers take a `SolidSession` in place of an `Authenticator`. `Authenticator` extends
   `SolidSession`, thus the call of an app does not change.
7. Replace the reflection for resource types with the table `SolidResourceTypes`. On Android, a type of an
   app still works without a registration.
8. Move one package after the other to `commonMain`: access control, resources, notifications, sharing and
   the data modules. Sign-in stays in `androidMain` until phase 4.
9. Write `UrlSessionEngine` in `iosMain`. Test the two engines with one common contract, `HttpEngineTest`.
10. Move the tests to `commonTest`. They use `LocalServer`, a small web server for both platforms.

### Gates

- All tests of `api` pass on the JVM and on the iOS simulator.
- The architecture test finds no HTTP library outside the engines and the sign-in package.
- The live test passes against a server with WAC and a server with ACP.
- Solid Share compiles against a snapshot without a change.

### Result

| Check | Result |
|---|---|
| Place of the code of `api` | 10,716 lines in `commonMain`, 3,009 in `androidMain` (sign-in), 454 in `iosMain` |
| Tests of `Shared` | 240 on the JVM and 224 on the iOS simulator |
| Tests of `api` | 386 on the JVM and 329 on the iOS simulator |
| Community Solid Server 7.3.1, with WAC and with ACP | 11 live tests pass on each, on the JVM |
| Instrumented tests of `client` with the binders of `host` | 156 tests pass on an emulator with Android 14 |
| Solid Share against a snapshot | compiles without a change, 267 tests pass, the minified code has 7.17 MB (7.23 MB with 0.8.1) |

Rules that came from the work:

- **An address has one form.** `addressOf` gives it: escapes, a lower-case host, no default port, no `..`
  segment and no user name. A check of the text is thus also a check of the place where the request goes.
- **Each function of a manager returns a `SolidResult`.** A Kotlin exception that leaves a suspend function
  ends an iOS app. Thus a malformed address is a `SolidError.Malformed` and not an exception.
- **A server writes the list of a container.** A function can go along this list in the name of the user. It
  must then check each address with `pathInside`.
- **The cancellation of a caller stops a read and the upload of a stream.** A small write goes on to its end.

Facts about `NSURLSession` that the engine must know:

- After a `Basic`, `Digest`, `NTLM` or `Negotiate` challenge, the session sends the request a second time.
  A Solid server uses `Bearer` or `DPoP`, and then the session sends one request.
- The session uses a user name in the address for an `Authorization` header.
- The session keeps back the first bytes of a short `text/plain` stream.

At the end of this phase, the live test did not run on iOS, because there was no sign-in. Since phase 5, it
runs there too.

## 9. Phase 4 — Sign-in core in common code

**Goal:** the Solid-OIDC logic is common. Only the key store, the storage and the browser are platform code.

This phase has the highest risk. A mistake here can sign out users. Thus we split it into small steps.

### Steps

1. Write an own model of the session, `OidcSession`. It has the same fields as the AppAuth `AuthState`.
   Its codec reads **and writes** the AppAuth JSON format. Thus the file on the phone does not change,
   and a return to the older version stays possible.
2. Write the common OIDC client with `HttpEngine`: discovery, dynamic registration, authorization URL with
   PKCE, code exchange, refresh. The rules for the token endpoint stay: one try, one nonce retry, no
   automatic repeat.
3. Move `RefreshPolicy`, `SessionState`, `TokenRefreshCoordinator`, `ProfileManager` and `WebIdResolver` to
   common code. Their tests move with them.
4. Write JWT code in common: the DPoP proof (RFC 9449), the JWK thumbprint, and the check of an ID token.
   The signature itself comes from `ProofKeyStore`.
5. Android adapters:
   - `KeystoreProofKeys` keeps the key aliases, the algorithms and the retry after a pruned operation.
   - `DataStoreSessionStore` keeps the file, the key and the three-strike rule.
   - `createAuthenticationIntent` and `submitAuthorizationResponse` stay. AppAuth only opens the browser
     and receives the redirect.
6. Remove JJWT and its R8 rules when the common JWT code passes the same tests.

### Gates

- The golden session from phase 0 loads, refreshes and saves with an equal structure.
- A test on a phone updates an app from 0.8.1 to the new version. The session stays, and the next refresh
  works.
- A DPoP proof from the new code passes the check of JJWT in a test, for ES256, PS256 and RS256.

### Result

| Check | Result |
|---|---|
| Place of the code of `api` | 13,294 lines in `commonMain`, 823 in `androidMain`, 1,320 in `iosMain` |
| Golden session of 0.8.1 | loads, refreshes and saves with an equal structure |
| Update from 0.8.1 on an emulator, with its Android Keystore | sessions with ES256, ES384, ES512, RS256, RS384 and RS512 keys load; a request and a forced refresh work |
| Check of the proofs and the ID tokens with JJWT | each algorithm passes |
| Sign-in with a real browser on an emulator | works |
| Community Solid Server 7.3.1, with WAC and with ACP | 14 live tests pass on each, on the JVM and on the iOS simulator |
| Solid Share against a snapshot | compiles without a change, 267 tests pass, the minified code has 7.03 MB (7.23 MB with 0.8.1) |

Rules that came from the work:

- **The provider decides the algorithm.** The library compares the list of the provider with the keys that
  the device can make. It uses PS last, because the Community Solid Server refuses it in a proof.
- **Two forms of the proof exist.** Servers compare the address in a proof in two ways. `HttpExchange` tries
  both forms, and it remembers the right one for each server.
- **One part writes a session at a time.** `TokenRefreshCoordinator` holds a lock for each user. A refresh that
  ends after a new sign-in thus cannot put the old session back.

The work also found defects in the released sign-in code. They are in the changelog under "Bug fixes".

## 10. Phase 5 — iOS adapters

**Goal:** an iOS app signs in to a pod and uses each manager.

| Adapter | Apple API | Notes |
|---|---|---|
| `UrlSessionEngine` | `NSURLSession`, `NSURLSessionWebSocketTask` | a delegate stops automatic redirects |
| `KeychainProofKeys` | `SecKey` | ES256 in the Secure Enclave; a key in the Keychain for each other algorithm |
| `KeychainSessionStore` | Keychain | access after the first unlock, this device only |
| `WebAuthenticationBrowser` | `ASWebAuthenticationSession` | an `https` callback needs iOS 17.4 and an associated domain |

### Steps

1. Write the adapters in `iosMain`.
2. Add an iOS sample that signs in, lists the root container and writes a file.
3. Test the sample on the simulator with a local Community Solid Server.
4. Test on a real iPhone with the main providers. A simulator does not prove the Secure Enclave part.

### Limits on iOS

- There is no `client` and no `host` on iOS. iOS has no service that another app can bind to.
- The Secure Enclave has only P-256. A server that does not accept ES256 needs the Keychain key.
- iOS decides when background work runs. A refresh token thus stays unused for longer than on Android.
- The data in the Keychain stays when the user deletes an app. An empty file in the folder of the app
  shows if this is a new installation. The library then deletes the old accounts.

### Result

| Check | Result |
|---|---|
| Kotlin tests on an iPhone 16 with iOS 27.3.1 | 810 tests pass, 497 of them from `api`; the Keychain and the Secure Enclave are the real ones |
| Live tests on this iPhone, with WAC and with ACP | 14 of 14 pass on each |
| UI tests of the sample on this iPhone | sign in with the real sheet, list the pod, write a file, and sign out: pass. One test failed one time, directly after the unlock of the iPhone. We do not know why; the next five runs passed |
| Live tests on the JVM and on the iOS simulator, with WAC and with ACP | 15 pass on each; the new one is the sign-out at the provider |
| Sign-in or a request with a provider from the internet | not done; see the list below |

Facts about iOS that the adapters must know:

- `ASWebAuthenticationSessionCallback` exists since iOS 17.4. The code finds this class by its name at run
  time. A direct use stops the app at its start on an older iOS.
- The Keychain needs an entitlement. A test program from Gradle gets it from `sectcreate`, and only on a
  simulator that runs.
- iOS stops a program without a screen after about 20 seconds. The app `KotlinTests` in `ios-sample` thus needs
  the debugger of Xcode.

These checks are open, because they need your accounts or your domain:

1. Sign in with a real provider on an iPhone, for example solidcommunity.net and login.inrupt.com. Use the
   sample.
2. Sign in with an `https` redirect. This needs the file `apple-app-site-association` on your website.
3. Use a session while the iPhone is locked, after the first unlock.
4. Run the tests on an iPhone with an iOS version before 27.

## 11. Phase 6 — CI, publication and documentation

1. **CI.** Add a macOS job for the iOS tests. The task names of a KMP module are different:

| Android library | KMP module |
|---|---|
| `:Shared:testDebugUnitTest` | `:Shared:testAndroidHostTest` and `:Shared:iosSimulatorArm64Test` |
| `:Shared:assembleDebug` | `:Shared:assemble` |
| `:Shared:lintDebug` | `:Shared:lintAndroidMain` |
| `Shared/build/outputs/aar/Shared-release.aar` | `Shared/build/outputs/aar/Shared.aar` |

2. **API guard.** Turn on `abiValidation` in each KMP module, and run `checkKotlinAbi` in CI.
3. **Publication.** Linux is enough: since Kotlin 2.2.20 the compiler makes the iOS libraries on each
   system, when a module has no `cinterop` part. Each module then has one artifact for each target. Test
   the result with a dry run into a local folder, and compile Solid Share and Solid Contacts against it.
4. **Documentation.** Update `CLAUDE.md`, `docs/project/architecture.md`, `docs/project/contributing.md`
   and the README with each phase. Add a page for iOS in phase 5.

### Result

| Check | Result |
|---|---|
| CI | a job on a Mac runs the tests on the iOS simulator and builds the sample. Section 12 has the result of the first run on GitHub |
| API guard | `checkKotlinAbi` compares the five KMP modules with the dumps in `<module>/api` |
| Publication | a dry run into a local folder makes all artifacts of the eight modules |
| Documentation | the site builds without a warning about a link; new page "Use it on iOS" |
| Solid Share, with a snapshot of all phases | both flavours compile without a change. 267 tests pass. The check for a release (`lintVital`) passes. R8 makes 200 KB less code than with 0.8.1 |
| Solid Contacts, with the same snapshot | compiles without a change, with Kotlin 2.3.21 and AGP 9.2.0 |
| A new KMP project outside the repository, with the same snapshot | The code of the page "Use it on iOS" compiles. The iOS framework links. An own Turtle format replaces the one of the library, on Android and on iOS. |

## 12. Phase 7 — The name Solid Services and small modules

**Goal:** a developer takes only the parts that an app needs. The name of the library does not say "Android" any
more, because the library is also for iOS.

### Steps

1. Give each part a module of its own: 19 modules and a BOM. The name of the folder, of the Gradle project and of the
   artifact is the same word.
2. Change the Maven group and the root package to `com.erfangholami.solidservices`. The package of a module has the
   name of the module, thus two modules never share a package.
3. Mark what is public only for another module with `@InternalSolidApi`. The compiler refuses it in an app.
4. Put the build code into convention plugins in `build-logic`. The build file of a module has only its plugins and
   its dependencies.
5. Move the button "Sign in with Solid" from `client` to `compose`. `client` thus does not bring Compose.
6. Write the script `docs/project/migrate-to-1.0.0.py`, which changes an app to the new names.
7. Write the site for 1.0.0.

### What changes for a user

- **The wire format.** The names of the classes are in each parcel. `client` 1.0.0 needs a Solid Share with `host`
  1.0.0. With an old Solid Share, a call gives `SolidAppOutdatedException`. An app with `client` 0.8 gets
  `SolidServiceConnectionException` from a Solid Share with `host` 1.0.0.
- **The data on a phone stays.** The names of the stores, of the keys and of the grants did not change. The sessions
  of 0.8.1 still load.

We did not keep the old names for the wire format. All known apps with `client` have the same owner, and a second set
of names would stay in the library forever.

### Result

| Check | Result |
|---|---|
| Unit tests | all tests of all modules pass, also with a live server with WAC and one with ACP |
| Golden parcels | 64 samples. Each difference to 0.8.1 is a new name |
| Solid Share, a copy | the script and small changes; both flavours compile, 267 tests pass, the minified `foss` release builds |
| Solid Contacts, a copy | only the script and the new coordinate; the release builds, the tests pass |
| The sample for `client`, a copy | the script, `client` and `compose`; the release builds |
| A new KMP project with the BOM, `auth` and `resources` | Android and iOS compile. It gets seven modules, and no code for sharing or contacts |
| The examples on the site | 139 compile for Android, and 51 for iOS |
| Instrumented tests, on GitHub | the 152 tests of `client` pass on an emulator, through a real binder |
| iOS, on GitHub | the 805 tests of 15 modules pass on the simulator, and the sample builds |
| iOS, on a phone | no test ran on a phone after this phase. The last one was in phase 5 |

## 13. Releases

### Before each release

1. Give the version its own heading in `CHANGELOG.md`. The release workflow looks for `## [X.Y.Z]`.
2. Write the entry in `docs/project/releases.md`. When an app must change, write it in
   `docs/project/upgrading.md`.
3. Run the live test against a server with WAC and a server with ACP.
4. Compile Solid Share against a snapshot in a local folder, and build its minified release.
5. Tag the commit.

### Versions

| Version | Content |
|---|---|
| 0.8.2 | only the corrections of the app grants. The first commit after the tag `v0.8.1` has them alone |
| 1.0.0 | all phases |

The first version of this plan had one release for each phase. We changed this, because the later phases found
defects that the older states also have. Only the complete state has all corrections and has passed all tests.

The new RDF code, the new sign-in code and the new names now come together. Thus be careful with the first app that
uses 1.0.0:

1. Give Solid Share with 1.0.0 to the closed test of Google Play first. Use accounts of more than one provider.
2. Install it as an update of the released app. The accounts must stay signed in.
3. Then give it to all users in steps, for example 10 % first. F-Droid has no steps, thus publish there last.
4. Publish the apps with `client` 1.0.0 after this. Until then, they get `SolidAppOutdatedException`.
5. Look at the reports of the app. The names `solid_auth_…` and `solid.auth.…` are about the sign-in.
6. If a server has a problem with Turtle, the app can ask for JSON-LD first. This is one line in the app, and it
   needs no new version of the library. See "Replace or add a syntax" in `docs/build/rdf.md`.

## 14. Risks

| Risk | Effect | What we do |
|---|---|---|
| A parcel layout or a class name changes | old client apps crash | golden parcel tests before the change |
| A stored session does not load | users must sign in again | keep the file format; golden session; update test on a phone |
| The JSON-LD reader misses a feature | a document loses data without an error | full algorithms and the W3C suite, not a subset; Turtle first |
| A server behaves differently with Turtle | reads or writes fail | test with a local Community Solid Server; the order is one line |
| A klib needs a newer Kotlin in the app | the app does not compile for iOS | the app moves to Kotlin 2.4 or later before it uses the iOS targets |
| The KMP Android plugin changes in a new AGP version | the build breaks | pin the AGP version of the library |

## 15. Decisions for the owner

Each row has a default. The work uses the default until you change it.

| Question | Default | Reason |
|---|---|---|
| What is the name of the library? | Solid Services, `com.erfangholami.solidservices` | decided by the owner on 2026-12-28, for 1.0.0 |
| Do the GitHub repository and the address of the site get the new name too? | not now | the names are in many links. GitHub redirects the old name after a rename; the site needs a new DNS entry |
| Is the engine in `datamodule` a stable public API? | not now | an app needs the opt-in `@InternalSolidApi`. A public engine is a promise for all versions 1.x |
| Which iOS version is the minimum? | 15 | this is the default of Kotlin. Only a sign-in with an `https` redirect needs iOS 17.4 |
| Does the library support Swift apps without Kotlin? | not now | this needs an XCFramework and a Swift API of its own |
| Do the modules get a `jvm` target for servers and desktop? | not now | sign-in needs one more set of adapters |
| Are the ports of `http` and `auth` public? | not now | a public port is a promise; no app needs one today |
| Is there a public function that finds the storage of a user? | not now | `StorageDiscovery` is internal; the iOS sample reads `pim:storage` itself |
| Does the host check the addresses in the calls of a data module? | yes, since 0.8.2 | a grant on a module covers only the containers of the module. The cost is one read of the type index for each module and minute |
