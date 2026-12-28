# Architecture

## Modules and Integration Paths

The published Gradle modules make a layered chain. `Shared` holds the common types; `api`, `client`
and `host` all build on it. All modules go to Maven Central, and a third-party app integrates along
**one of two paths** — or, if it wants to be a host itself, adds the third. Two small parts arrive with
them: [`ipc`](#ipc), the contract between `client` and `host`, and the three
[RDF modules](#rdf-core-rdf-turtle-and-rdf-jsonld) below `Shared`.

`api`, `Shared` and the RDF modules are Kotlin Multiplatform libraries for Android and iOS. The modules
`ipc`, `client` and `host` are Android libraries, because iOS has no service that another app can use.

- **Path 1 — embedded (`api`):** depend on `api` and reach the Solid pod **directly**, performing
  your own login and signing every request in-process. Self-contained — no host app needs to be
  installed, but your app manages its own credentials and keys, and nothing scopes what it may do.
  This is the only path [on iOS](../start/ios.md).
- **Path 2 — single sign-in (`client`):** depend on `client` and delegate over **AIDL IPC** to the
  installed host app, [Solid Share](https://solidshare.app), which holds the credentials and talks
  to the pod for you. One shared login across every Solid app on the device, no token handling in
  your app, and the user decides what your app may reach.
- **Hosting (`host`):** depend on `host` to *be* the app on the other end of Path 2 — the five AIDL
  binders, the access policy, the grant store and the consent protocol. Solid Share is built on it;
  the library ships no app of its own.

```mermaid
graph TD
    %% ── Consumers: the two integration paths ──
    TPA1["Third-party app<br/><b>Path 1 · embedded</b><br/>self-hosted auth and keys"]
    TPA2["Third-party app<br/><b>Path 2 · single sign-in</b><br/>delegates to Solid Share"]

    subgraph CLIENT["client — IPC SDK (Maven Central)"]
        direction TB
        CL_ENTRY["Solid — get*Client()"]
        CL_PROXY["SignIn · Resource · Contacts · Tickets ·<br/>Sharing · Notifications clients"]
        CL_CONN["HostResolver · ServiceConnector · SolidException"]
    end

    subgraph HOST["host — host-side SDK (Maven Central)"]
        direction TB
        HO_BIND["5 AIDL binders<br/>Authenticator · Resource · DataModules ·<br/>Sharing · Notifications"]
        HO_POLICY["AccessGuard · ScopedAccessPolicy ·<br/>VerbAccess · ModuleRootResolver"]
        HO_STORE["AppGrantStore · AuthorizeProtocol ·<br/>CallerIdentity · HostService"]
    end

    subgraph API["api — direct Solid access, Android and iOS (Maven Central)"]
        direction TB
        AP_AUTH["Authenticator — OIDC,<br/>DPoP or Bearer, multi-account"]
        AP_RES["SolidResourceManager"]
        AP_SHARE["SharingManager · NotificationsManager ·<br/>contacts and tickets data modules"]
        AP_HTTP["SolidHttpClient + cache ·<br/>WAC / ACP access backends"]
    end

    subgraph IPC["ipc — the contract of the border (Maven Central)"]
        direction TB
        IPC_AIDL["AIDL service + parcelable defs"]
        IPC_HOST["SolidHostContract · IpcEnvelope"]
    end

    subgraph SHARED["Shared — common types · RDF, Android and iOS (Maven Central)"]
        direction TB
        SH_MODEL["model/ — resource · sharing ·<br/>contacts · profile · access · grant"]
        SH_RDF["rdf/ mappings · vocab/ · http/"]
    end

    subgraph RDF["RDF modules — pure Kotlin, JVM and iOS (Maven Central)"]
        direction TB
        RDF_CORE["rdf-core<br/>RdfQuad · the RdfFormat port"]
        RDF_TURTLE["rdf-turtle<br/>Turtle · N-Triples · N-Quads"]
        RDF_JSONLD["rdf-jsonld<br/>JSON-LD 1.1"]
    end

    APP["Solid Share<br/>(its own repository)"]
    POD["Solid Pod"]

    %% Path 1 — embed api, talk to the pod directly
    TPA1 -->|depends on| API
    API -->|"HTTPS · DPoP or Bearer"| POD

    %% Path 2 — use client, which IPCs into the host app
    TPA2 -->|depends on| CLIENT
    CLIENT -.->|"AIDL IPC, bound by action"| HO_BIND
    APP -->|depends on| HOST
    HOST --> API

    %% Foundation dependencies
    API --> SHARED
    CLIENT --> IPC
    HOST --> IPC
    IPC --> SHARED
    SHARED --> RDF
    RDF_TURTLE --> RDF_CORE
    RDF_JSONLD --> RDF_CORE

    %% Outlines only — fills and text follow the page theme, so this reads in light and dark.
    classDef consumer stroke:#4285f4,stroke-width:2px;
    classDef pod stroke:#ea4335,stroke-width:2px;
    class TPA1,TPA2 consumer
    class POD pod

    style CLIENT stroke:#34a853,stroke-width:2px
    style API stroke:#34a853,stroke-width:2px
    style IPC stroke:#34a853,stroke-width:2px
    style SHARED stroke:#34a853,stroke-width:2px
    style RDF stroke:#34a853,stroke-width:2px
    style HOST stroke:#34a853,stroke-width:2px
    style APP stroke:#f9ab00,stroke-width:2px
```

Both paths run the **same `api` engine** against the pod — the difference is *where* it runs: in the
third-party app's own process (Path 1), or inside the host app's process behind AIDL (Path 2).
`api`, `client` and `host` each depend on `Shared`; `client` and `host` through `ipc`. `host` also
depends on `api`.

Package roots: `…api`, `…client`, `…host` and `…shared` under
`com.erfangholami.androidsolidservices`. The module `ipc` uses packages below `…shared`: the package
names are part of the AIDL descriptors, and older apps use them.

!!! note "The Android Solid Services app is discontinued"
    Until 0.7.2 this repository also built an `app` module — the host app of the same name. It was
    removed at 0.8.0, when [Solid Share](https://solidshare.app) took over hosting, and the `host`
    library is what it left behind. A 0.7.2 app and a 0.7.2 `client` still work together; neither
    talks to 0.8.0.

---

## IPC: How Apps Communicate

Apps that take the single-sign-in path (`client`) **never talk directly to the Solid pod**. They bind to one of the AIDL services in the host app, which uses the `api` module to reach the pod over authenticated HTTPS. (Apps on the embedded path link `api` and make these same calls in-process.)

Binding is **by intent action** — the six actions in `SolidHostContract` — inside the host's package, and the SDK binds only to Solid Share. That keeps the host free to name, move or merge its service classes without breaking installed apps.

```mermaid
graph LR
    subgraph "Third-party app process"
        C["client SDK<br/>Solid.get*Client()"]
    end
    subgraph "Solid Share process"
        SVC["host binders (AIDL)<br/>Authenticator · Resource · DataModules<br/>Sharing · Notifications"]
        GUARD["AccessGuard + ScopedAccessPolicy<br/>over the app's AppGrant"]
        API["api<br/>SolidHttpClient · DPoP/Bearer · response cache"]
        SVC --> GUARD
        GUARD --> API
    end
    POD["Solid Pod"]

    C -- "AIDL IPC" --> SVC
    API -- "HTTPS + DPoP/Bearer" --> POD
```

Each `client` entry point binds by its own action, and the host answers with the matching binder:

| `client` entry point             | `SolidHostContract` action | `host` binder          | Responsibility                    |
|----------------------------------|----------------------------|------------------------|-----------------------------------|
| `Solid.getSignInClient()`        | `ACTION_AUTHENTICATOR`     | `AuthenticatorBinder`  | Session state, the app's grant    |
| `Solid.getResourceClient()`      | `ACTION_RESOURCES`         | `ResourceBinder`       | CRUD on pod resources             |
| `Solid.getContactsDataModule()` / `getTicketsDataModule()` | `ACTION_DATA_MODULES` | `DataModulesBinder` | Contacts, address books, tickets |
| `Solid.getSharingClient()`       | `ACTION_SHARING`           | `SharingBinder`        | Shares, access grants             |
| `Solid.getNotificationsClient()` | `ACTION_NOTIFICATIONS`     | `NotificationsBinder`  | LDN inbox                         |

There is a sixth action, `ACTION_AUTHORIZE`, which is an Activity rather than a service: it is what `AuthorizeWithSolid` launches for the consent screen.

Each service is an Android **bound service**. Every call waits for its binding, so nothing has to be collected first; the `Flow<Boolean>` connection state each client exposes is for UI.

AIDL interface definitions (both parcelable types and service contracts) live in `ipc/src/main/aidl/`.

---

## Authentication: OpenID Connect (DPoP or Bearer)

All steps of the auth flow are code of `api`, and they are the same on Android and iOS. Each platform only opens the browser: Android with the activities of the **AppAuth** library (`net.openid:appauth`), and iOS with `ASWebAuthenticationSession`. Token binding is **negotiated** from the provider's discovery document: if it advertises DPoP (Demonstration of Proof-of-Possession) support via `dpop_signing_alg_values_supported`, the SDK uses DPoP; otherwise it falls back to standard **Bearer** tokens.

1. User enters their WebID or selects an OpenID provider.
2. The SDK resolves the OIDC issuer from the WebID document.
3. The browser opens the provider's login page.
4. The provider redirects back with an authorization code.
5. The SDK exchanges the code for access + refresh tokens.
6. Every subsequent pod request carries an `Authorization: <DPoP|Bearer> <token>` header; when DPoP was negotiated, a freshly signed DPoP proof is attached as well — binding the token to the request and preventing replay.

When DPoP is in effect, each account has its **own DPoP key pair**: in the Android Keystore, or in the Secure Enclave of iOS. Multi-account state (profiles, tokens) is **encrypted at rest**. Android keeps it with **DataStore** (AES-256-GCM via an Android Keystore key), and iOS keeps it in the Keychain. Login can use either dynamic client registration or a hosted **Solid-OIDC Client ID Document** (`clientId`). Token refresh is nonce-aware (per-origin DPoP nonces, retry on `use_dpop_nonce`) and resilient — a recoverable failure no longer forces a re-login.

---

## Module Breakdown

### Shared (`com.erfangholami.androidsolidservices.shared`)

Common types shared across all modules. Published implicitly as a transitive dependency. It is a Kotlin
Multiplatform library: the models, the vocabularies and the RDF mappings also run on iOS. Since 0.5.0
it is organized into intent-based packages (`model/`, `rdf/`, `http/`, `result/`, `error/`, `util/`,
`vocab/`), and its public API exposes only plain types — a `String` content-type and a `SolidHeaders`
value type rather than okhttp types. RDF text goes through `SolidRdf`, which holds the installed
[RDF syntaxes](#rdf-core-rdf-turtle-and-rdf-jsonld).

| Area              | Contents                                                                                              |
|-------------------|-------------------------------------------------------------------------------------------------------|
| Resource model    | `Resource` → `RDFResource` / `NonRDFResource` → `SolidRDFResource` / `SolidNonRDFResource` / `SolidContainer` (with `size` / `createdTime` / `lastModified` accessors since 0.5.0) |
| Result types      | `SolidResult<T>` (sealed: `Success`, `Failure`) with typed `SolidError`, `SolidHeaders`, `HTTPConstants` |
| Data module types | `AddressBook`, `AddressBookList`, `Contact`, `SolidContact`, `SolidContactList`, `ContactData`, `FullGroup`, `NewTicket`, `Ticket`, `TicketList` |
| Sharing types     | `GivenShare`, `ReceivedShare`, `ShareMode`, `ShareReceiver`, `AccessGrant`, `CatalogEntry`, `ShareNotification`, `ShareRequest` (0.5.0) |
| App-grant types   | `AccessLevel`, `GrantTarget`, `GrantEntry`, `AppGrant`, `AccessRequest`, `RequestedTarget`, `DataModuleId` (0.8.0) |
| Patch type        | `N3Patch` — type-safe DSL and diff factory for [Solid N3 Patch](https://solidproject.org/TR/protocol#n3-patch) documents |
| Vocabulary        | `LDP`, `VCARD`, `ACL`, `ACP`, `OWL`, `DC`, `RDFS`, `Solid` constants                                  |
| Parcels           | `@CommonParcelize` and `CommonParcelable`: `@Parcelize` and `Parcelable` on Android, nothing on iOS   |

### ipc

The contract between `client` and `host`. An Android library, because iOS has no service that another
app can bind to.

| Part | Contents |
|---|---|
| AIDL | The five service interfaces, the generic callbacks, and one parcelable declaration for each model that crosses the border |
| `IpcEnvelope` | The `Bundle` that carries each result |
| `SolidHostContract` | The host package, the account type and the seven intent actions (0.8.0; the client marker 0.8.1) |

The class names, the order of the parcel fields and the AIDL descriptors are a wire format. An app with
an older `client` must work with a newer host, thus a test compares each parcel with the bytes of
release 0.8.1.

### rdf-core, rdf-turtle and rdf-jsonld

These three modules read and write RDF text. They are Kotlin Multiplatform modules in pure Kotlin, for
the JVM, Android and iOS. They know nothing of Solid and nothing of the other modules.

| Module | Contents |
|---|---|
| `rdf-core` | `RdfQuad`, `Iri` (RFC 3986), and the port: `RdfFormat` with its `RdfReader` and `RdfWriter`, and `RdfFormats`, the ordered set of the installed syntaxes. It has no parser. |
| `rdf-turtle` | Turtle 1.1, N-Triples and N-Quads. |
| `rdf-jsonld` | JSON-LD 1.1: a document to quads, and quads to a flat document. |

`SolidRdf` in `Shared` is the only file that names the two adapters. The library asks a server for the
syntaxes in the order of that set: Turtle, then JSON-LD, N-Triples and N-Quads.

#### Replace or add a syntax

You can replace the code of one syntax, or add a new syntax, without a change in this library:

1. Implement `RdfFormat` from `rdf-core`. Give it the media types, a reader, and a writer if it can write.
2. Install it at the start of your app, before the first call.

    ```kotlin
    import com.erfangholami.androidsolidservices.shared.rdf.SolidRdf

    SolidRdf.install(SolidRdf.defaults + MyTurtleFormat())
    ```

A format with a known media type replaces the old one and keeps its place in the order. A format with a
new media type goes to the end.

You can also change only the order. This line asks each server for JSON-LD first:

```kotlin
SolidRdf.install(
    RdfFormats(SolidRdf.defaults.formats.sortedByDescending { "application/ld+json" in it.mediaTypes }),
)
```

A reader must obey these rules:

- It must not use the network. If it needs a remote document, it throws `RdfDocumentRequiredException`
  with the address. The library loads the document through its own safe loader and reads again.
- Its error message must not show data of the document. It names the line and the column.
- It must limit the depth of its recursion.

### api (`com.erfangholami.androidsolidservices.api`)

Direct Solid server communication. Used internally by the host app and available as a standalone library.

| Class                                                               | Role                                       |
|---------------------------------------------------------------------|--------------------------------------------|
| `SolidAccounts` / `SolidAccountsImplementation`                     | The accounts, the active user and the sign-out, for code of both platforms |
| `Authenticator` / `AuthenticatorImplementation`                     | `SolidAccounts` plus the sign-in in a browser. Each platform has its own `Authenticator`. |
| `SignIn`, `OidcClient`, `IdTokenVerifier`, `TokenRefreshCoordinator` | The steps of OIDC and OAuth: sign-in, tokens, checks and refresh |
| `SolidResourceManager` / `SolidResourceManagerImplementation`       | CRUD on pod resources (+ `head`/`patch`/`createInContainer`) |
| `SolidContactsDataModule` / `SolidContactsDataModuleImplementation` | Contacts data module                       |
| `SharingManager` / `SharingManagerImplementation`                   | Resource sharing — WAC/ACP grants, index, share links (0.5.0) |
| `NotificationsManager` / `NotificationsManagerImplementation`       | LDN inbox — offers, requests, accept/reject (0.5.0) |
| `AccessBackend` (`WacBackend` / `AcpBackend`)                       | Internal access-control writers behind sharing (0.5.0) |
| `SolidHttpClient` / `SolidResponseCache`                            | Solid HTTP client + in-memory response cache (0.5.0) |
| `ProofSigner`                                                       | Signs DPoP proof JWTs when the provider supports DPoP (per-account keys) |

#### The code of a platform

Common code speaks to the platform only through these small interfaces. Each of them has one adapter for
Android and one for iOS. A new platform, or another HTTP library, needs only a new adapter.

| Port | Android | iOS |
|---|---|---|
| `HttpEngine` | `OkHttpEngine` | `UrlSessionEngine` |
| `ProofKeyStore` | `KeystoreProofKeys` | `KeychainProofKeys` |
| `SessionStore` | `DataStoreSessionStore` | `KeychainSessionStore` |
| The browser | the activities of AppAuth | `WebAuthenticationBrowser` |

These ports are internal for now. The port for the RDF syntaxes is public:
[`RdfFormat`](#replace-or-add-a-syntax).

#### Add a feature

A feature is a package of its own in `api`: the public interface, and the implementation below
`implementation/`. It uses `SolidResourceManager` for all requests, and it knows no platform. Put its models
into `Shared`. If the feature is a new kind of thing on a pod, make a
[data module](adding-a-data-module.md): most of the code is already there.

### client (`com.erfangholami.androidsolidservices.client`)

IPC client library. No direct pod access — all calls are proxied through the host app.

| Class                      | Role                                                                               |
|----------------------------|------------------------------------------------------------------------------------|
| `Solid`                    | Entry point: `getSignInClient()`, `getResourceClient()`, `getContactsDataModule()`, `getSharingClient()`, `getNotificationsClient()` |
| `SolidSignInClient`        | Auth IPC client                                                                    |
| `SolidResourceClient`      | Resource CRUD IPC client (`head`/`patch`/`update(ifMatch)` since 0.5.0)            |
| `SolidContactsDataModule`  | Contacts IPC client                                                                |
| `SolidSharingClient`       | Resource sharing IPC client (0.5.0)                                                |
| `SolidNotificationsClient` | LDN inbox IPC client (0.5.0)                                                       |
| `ServiceConnector`         | Shared, self-healing AIDL bind/callback plumbing (0.5.0)                           |
| `HostResolver`             | Finds the host, and fails fast with a typed message when it is missing (0.8.0)     |
| `SolidClientMarkerService` | An inert exported service the host matches in `<queries>`, so it can read this app's label and icon (0.8.1) |
| `SolidException` hierarchy | Typed exceptions for all failure modes                                             |

### host (`com.erfangholami.androidsolidservices.host`)

Host-side library, new in 0.8.0. Everything an app needs to be the other end of `client`.
[Solid Share](https://solidshare.app) is the app built on it; this repository ships no app.

| Class                                                    | Role                                                                   |
|----------------------------------------------------------|------------------------------------------------------------------------|
| `HostService`                                            | `Service` base owning the dispatch scope and caller attribution         |
| `AuthenticatorBinder`, `ResourceBinder`, `DataModulesBinder`, `SharingBinder`, `NotificationsBinder` | The five AIDL implementations, one per service action |
| `AccessGuard` / `AccessPolicy` / `ScopedAccessPolicy`     | The check every verb passes through, against the caller's grant          |
| `VerbAccess`                                             | The verb table in code — which level each operation needs               |
| `AppGrantStore` / `DataStoreAppGrantStore`               | Grants as JSON under one Preferences key, with revocation                |
| `ModuleRootResolver` / `DataModuleRootResolver`          | Where a data module lives on a pod, cached                              |
| `AuthorizeProtocol` / `CallerIdentity`                   | The Intent protocol and caller identity a consent screen builds on       |
| `HostSession` / `AuthenticatorHostSession`               | Session state over the `api` `Authenticator`                            |

---

## Technology Summary

| Technology                     | Version / Notes                              |
|--------------------------------|----------------------------------------------|
| Kotlin                         | Coroutines, Flow, serialization              |
| Jetpack Compose                | UI — no XML views                            |
| AIDL                           | Cross-process communication                  |
| AppAuth (`net.openid:appauth`) | Opens the browser for the sign-in on Android |
| `SolidHttpClient`              | Custom Solid HTTP client on OkHttp (Android) and `NSURLSession` (iOS); in-memory response cache since 0.5.0 |
| `rdf-core`, `rdf-turtle`, `rdf-jsonld` | RDF in pure Kotlin (Kotlin Multiplatform): Turtle, N-Triples, N-Quads and JSON-LD 1.1. They replace Titanium JSON-LD. |
| DataStore                      | Local persistence on Android (Preferences + a kotlinx.serialization JSON `Serializer`); token store encrypted at rest (AES-256-GCM, Android Keystore) since 0.5.0; `host` keeps app grants here too |
| Keychain, Secure Enclave       | The accounts and the DPoP keys on iOS        |
| kotlinx.serialization          | JSON serialization (replaced Gson in v0.3.0) |
| Min SDK                        | 26 (Android 8.0), iOS 15                     |
| Target / Compile SDK           | 36 / 37                                      |
| JVM target                     | 17                                           |

## Monitoring

The libraries report nothing by themselves. A host application installs a sink and decides where
the reports go; Solid Share installs a Firebase one in its Play build and none in its F-Droid
build.

### Why the libraries stay Firebase-free

All libraries are published to Maven Central and compiled into third-party applications.
Making them depend on Firebase would force every consumer to add a Firebase project and a
`google-services.json`, and would route SDK telemetry into *their* Firebase project — a poor fit
for an SDK whose whole purpose is keeping personal data under the user's control.

Instead the libraries emit through a small interface in `shared.telemetry`:

```
libraries  ──emit──▶  Telemetry (facade)  ──▶  TelemetrySink
                                                    │
                          no sink installed ────────┤──▶ no-op, nothing collected
                          host installs a bridge ───┴──▶ the host's own backend
```

Nothing is collected or transmitted until a host application calls `Telemetry.install(...)`. The
libraries add no monitoring dependency of any kind.

### What is reported

| Signal | Source | Destination |
| --- | --- | --- |
| Uncaught crashes | Whole app process, incl. binder threads | Crashlytics |
| Swallowed data-module exceptions | `host` `AidlDispatch` | Crashlytics (non-fatal) |
| Non-transport request faults | `SolidHttpClient.solidFailure` | Crashlytics (non-fatal) |
| Transport failures (offline, reset) | `SolidHttpClient.solidFailure` | Crashlytics breadcrumb only |
| Requests for a WebID with no usable session | `SolidHttpClient.solidFailure` | Crashlytics breadcrumb only |
| Terminal token-refresh failures | `TokenRefreshCoordinator` | Crashlytics (non-fatal) + `solid_auth_refresh` trace |
| HTTP request timing | `SolidHttpClient.send` | Performance (network span) |
| IPC bind latency and binder deaths | `client` `ServiceConnector` | Performance + breadcrumbs |
| App start, screen rendering | Firebase SDK | Performance |

A dropped connection is a fact of mobile life, not a defect, so `IOException` is recorded as a
breadcrumb rather than a non-fatal. That keeps a device going offline from generating hundreds of
identical Crashlytics reports while still leaving the context attached to whatever is reported next.
The same holds for a request made for a WebID whose session has expired or was never signed in: it
fails as `SolidError.NotAuthenticated` before touching the network and leaves a breadcrumb, because
the expiry itself was already reported once by the refresh coordinator.

### Attributing failures to the integrating app

Every report carries a `calling_app` custom key naming the application whose IPC call was being
serviced, or `self` when the work started in the host's own UI.
`CallerAttribution.currentCaller()` reads `Binder.getCallingUid()` and resolves it through
`PackageManager`, caching successful lookups.

The read happens in `beginAttributedCall()` **before** `launch`, because a caller's identity is only
visible while the binder transaction is still on the stack — by the time the coroutine runs,
`getCallingUid()` reports the host process itself. `dispatchDataModule` carries the resolved name into
its closure and attaches it to the report directly.

Note that Crashlytics custom keys are process-global, so under genuinely concurrent calls from two
different apps the `calling_app` key on a deep `api` non-fatal reflects the most recent caller rather
than the one that failed. The per-report attribute on `dispatchDataModule` is exact.

### Privacy

A Solid pod URL's path names the user's containers and resources, so no path ever reaches Firebase.

- **Manual network spans report the origin only** — `scheme://host[:port]`, via
  `URI.telemetryOrigin()` in `api/src/commonMain/kotlin/com/erfangholami/androidsolidservices/api/transport/TelemetryOrigin.kt`. This is enough to break latency down per
  pod provider without describing what the user stores there.
- **Automatic Performance instrumentation is disabled** in the host. The Firebase Performance
  Gradle plugin rewrites bytecode to trace every OkHttp call with its complete URL, which would
  defeat the above.
- **No Firebase Analytics.** Crashlytics breadcrumb-from-Analytics integration is not wired up.
- WebIDs, pod resource paths, tokens and refresh-token fingerprints are never sent as attributes.

### Release only

In Solid Share, collection is a **release-build feature**: debug builds initialise Firebase but
gather nothing, and the F-Droid flavour carries no Firebase at all. A host that installs a sink
should gate it the same way, so development never ships noise to a dashboard.

### Plugging in your own backend

Any host — or any app embedding `api` — can capture the same signals without Firebase by
implementing `TelemetrySink`:

```kotlin
class SentryTelemetrySink : TelemetrySink {
    override fun startSpan(name: String): TelemetrySpan = /* … */
    override fun startNetworkSpan(url: String, method: String): TelemetryNetworkSpan = /* … */
    override fun recordException(throwable: Throwable, attributes: Map<String, String>) {
        Sentry.captureException(throwable)
    }
    override fun log(message: String) = Sentry.addBreadcrumb(message)
    override fun setKey(key: String, value: String) = Sentry.setTag(key, value)
}

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Telemetry.install(SentryTelemetrySink())
    }
}
```

`Telemetry` isolates sink failures: an exception thrown by a sink is swallowed rather than
propagated into SDK code, so a broken backend can never break a pod operation.

#### What the SDK author can and cannot see

| Integration | Where the code runs | Visible in the host's console |
| --- | --- | --- |
| `client` + the host app installed | `client` in the integrator's process; **`api` in the host process** | Yes for everything `api` does, tagged with `calling_app`. No for the integrator's own process. |
| `api` embedded directly | Entirely in the integrator's process | **Nothing.** |

There is no supported way to change the second row: `FirebaseCrashlytics.getInstance()` takes no
`FirebaseApp`, so a library cannot report to a Crashlytics project other than its host app's, and
installing an uncaught-exception handler from a library would break the host's own crash reporting.
A library embedded in someone else's app can only report where that app tells it to — which is what
`TelemetrySink` is for.

### Making collection user-consented

If collection follows the build type, put it behind a user opt-in instead by reading the stored
preference where the build flag was, and re-running the installer when the preference changes:

```kotlin
crashlytics.setCrashlyticsCollectionEnabled(userOptedIn)
performance.isPerformanceCollectionEnabled = userOptedIn
if (userOptedIn) Telemetry.install(FirebaseTelemetrySink(crashlytics, performance))
else Telemetry.uninstall()
```

`Telemetry.uninstall()` restores the no-op sink, so the libraries go quiet immediately.
