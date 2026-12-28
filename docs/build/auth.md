---
title: Sign in & accounts
description: Get a WebID to call with, keep the session alive, and handle several Solid accounts on one device.
tags:
  - authentication
  - accounts
  - oidc
---

# Sign in & accounts

Each call to a pod needs a WebID. This page shows how you get one, how you keep it, and what to do when a
device has more than one.

Through Solid Share, you write almost no code for the sign-in: Solid Share has the login, and it asks the
user what your app can do. Direct to the pod, your app starts the sign-in, and the module `auth` does the
work: the OpenID Connect flow, the DPoP proofs, the nonces and the refresh of the tokens.

An iOS app always goes direct to the pod. The recipes on this page show the sign-in on Android. The page
[Use it on iOS](../start/ios.md) shows it on iOS. All other parts of this page apply to both platforms.

## What you can build

- A sign-in that uses the account that the user already has on the phone.
- A list of accounts, for a user with a private pod and a pod for work.
- A session that stays after a restart, and that gets new tokens on its own.
- A sign-out that also ends the session at the provider.

## Setup

=== "Through Solid Share"

    ```kotlin title="build.gradle.kts"
    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:client")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.client.Solid

    val signIn = Solid.getSignInClient(context)
    ```

=== "Direct to the pod"

    ```kotlin title="build.gradle.kts"
    android {
        defaultConfig {
            // The scheme of the address that the browser opens after the sign-in.
            manifestPlaceholders["appAuthRedirectScheme"] = "com.example.yourapp"
        }
    }

    dependencies {
        --8<-- "bom.kts"
        implementation("com.erfangholami.solidservices:auth")
    }
    ```

    ```kotlin
    import com.erfangholami.solidservices.auth.Authenticator

    val authenticator = Authenticator.getInstance(context)
    ```

## Recipes

### Sign a user in

=== "Through Solid Share"

    ```{ .kotlin .annotate }
    class MainActivity : ComponentActivity() {

        // Register during creation, not in a click handler. (1)!
        private val authorize = registerForActivityResult(
            AuthorizeWithSolid(AccessRequest(level = AccessLevel.EDIT, targets = listOf(RequestedTarget.Path("notes/")))),   // (2)!
        ) { result ->
            when (result) {
                is SolidSignInResult.Authorized -> onSignedIn(result.webId, result.grant)
                SolidSignInResult.Dismissed     -> showMessage("Sign-in cancelled")
                is SolidSignInResult.Failed     -> showError(result.exception)
            }
        }

        private fun startSignIn() = authorize.launch(Unit)
    }
    ```

    1. Android accepts a contract only before the activity starts. A later registration throws an
       exception.
    2. What your app asks for. The user sees it on the consent screen, and can change it.
       `result.grant` is what the user approved. See [App access](app-access.md).

    Your app opens the consent screen from its own screen, thus the sign-in needs no permission of Android.
    Call `Solid.isHostInstalled(context)` first. When it gives `false`, offer
    `Solid.hostInstallIntent(context)`.

=== "Direct to the pod"

    ```kotlin
    val (intent, error) = authenticator.createAuthenticationIntent(
        oidcIssuer = "https://solidcommunity.net",
        appName = "Your App",
        redirectUri = "com.example.yourapp:/callback",
        clientId = "https://yourapp.example/client.jsonld",   // (1)!
    )
    if (intent != null) login.launch(intent)

    // …then, in the result callback:
    val webId = authenticator.submitAuthorizationResponse(result.data)
    ```

    1. Optional, but use it: see the warning below.

    On iOS, one function does all of this: [`signIn`](../start/ios.md#sign-a-user-in) opens the browser
    and gives the WebID.

    !!! danger "A registration without a client ID ends"
        Without a `clientId`, the library registers your app at the provider during the sign-in. Inrupt
        deletes such a registration after 24 hours, and **the refresh token stops with it**. The user then
        sees a session that ends one time each day. To prevent this, put a
        [Client ID Document](../reference/client-id-document.md) on your website, and give its address as
        `clientId`.

### The sign-in button

The module `compose` has the button "Sign in with Solid" for Jetpack Compose. It needs no other module of this
library, thus you can use it on both ways:

```kotlin title="build.gradle.kts"
implementation("com.erfangholami.solidservices:compose")
```

```kotlin
import com.erfangholami.solidservices.compose.SignInButton

SignInButton(onClick = { startSignIn() })
```

### Look for a session first

Do this before you show the button. If not, you ask a user to sign in who is already signed in.

=== "Through Solid Share"

    ```kotlin
    val account = signIn.getAccount(webId)      // suspend; null when this app holds no grant
    if (account != null) proceed(account.webId, account.grant) else startSignIn()
    ```

    The user can change the grant in Solid Share at any time. Thus read it each time, and do not store it.

=== "Direct to the pod"

    ```kotlin
    if (authenticator.isUserAuthorized()) {
        proceed(authenticator.getActiveWebId())
    } else {
        startSignIn()
    }
    ```

### Show the connection

Through Solid Share, each client has a connection to a service. A call waits for it, thus you do not need to
wait yourself. The state is there for a screen that shows it:

```kotlin
signIn.authServiceConnectionState().collect { connected -> render(connected) }
```

Direct to the pod, there is no such connection.

### Handle several accounts

=== "Through Solid Share"

    Solid Share has the list of the accounts. Your app gets the WebID that the user selected, and it gives
    this WebID to each call.

    ```kotlin
    val account = signIn.getAccount(webId) ?: return
    resources.readStream(account.webId, uri)     // routed to that account's session
    ```

=== "Direct to the pod"

    ```kotlin
    val all = authenticator.getAllLoggedInProfiles()
    authenticator.setActiveWebId(all.first().webId?.getIdentifier().orEmpty())

    // Observe instead of polling:
    authenticator.loggedInProfilesFlow.collect { profiles -> render(profiles) }
    authenticator.expiredProfilesFlow.collect { expired -> promptReauth(expired) }
    ```

### Notice an expired session

The end of a session is a **state**, and not an error. The account stays in the list with a mark, thus your app
can ask the user to sign in again, and no data of the user is lost. Until then, each request for this account
fails at once with a `SolidError.NotAuthenticated`. Through Solid Share, this is a
`SolidNotLoggedInException`.

```kotlin
authenticator.expiredProfilesFlow.collect { expired ->
    expired.forEach { promptReauth(it) }
}
```

### Sign out

=== "Through Solid Share"

    ```kotlin
    if (signIn.disconnectFromSolid(webId)) returnToSignIn()
    ```

    This removes the grant of **your app**. The user stays signed in to Solid Share, and their other apps
    see no change.

=== "Direct to the pod"

    ```kotlin
    val (intent, error) = authenticator.getTerminationSessionIntent(
        webId = webId,
        logoutRedirectUrl = "com.example.yourapp:/callback",   // (1)!
    )
    if (intent != null) logout.launch(intent)

    authenticator.removeProfile(webId)     // drops the local session too
    ```

    1. Use the redirect address of the sign-in: the provider accepts only an address that it knows. With a
       Client ID Document, the address must also be in its
       [`post_logout_redirect_uris`](../reference/client-id-document.md).

## How it flows

```mermaid
sequenceDiagram
    autonumber
    participant App as Your app
    participant Host as Solid Share
    participant IdP as Solid provider
    participant Pod as Solid pod

    App->>Host: AuthorizeWithSolid.launch(request)
    Note over Host: the user picks an account and<br/>approves, narrows or widens the request
    Host->>IdP: authorization request (+ Client ID Document), first sign-in only
    IdP-->>Host: code, after the user signs in
    Note over Host: mints a per-account DPoP key<br/>in the Android Keystore
    Host->>IdP: token request + DPoP proof
    IdP-->>Host: DPoP-bound access + refresh token
    Note over Host: validates the ID token, and the<br/>issuer against the WebID
    Host-->>App: Authorized(webId, grant)

    App->>Host: any pod call, with that webId
    Note over Host: the grant covers the call, or it fails<br/>with NotPermissionException
    Host->>Pod: request + fresh DPoP proof
    Pod-->>Host: 200
    Host-->>App: result — never a token
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `SolidNotLoggedInException` | no usable session for that WebID, including one that expired | send the user through sign-in again |
| `SolidAppNotFoundException` | Solid Share is not installed, or only the old Android Solid Services app is | offer `Solid.hostInstallIntent(context)` |
| `SolidAppOutdatedException` | Solid Share is too old for this version of `client` | ask the user to update Solid Share, with the same intent |
| `SolidServiceConnectionException` | the binding dropped and did not come back within the timeout | retry; the connector rebinds by itself |
| `NotPermissionException` | the call is outside what the user granted | ask again with an `AccessRequest` that names what you need — [App access](app-access.md) |
| A session that dies about once a day | dynamic registration expired — Inrupt drops them after 24h | host a [Client ID Document](../reference/client-id-document.md) and pass `clientId` |
| `401` that re-authenticating does not fix | the pod wants a DPoP nonce, not a new login | already handled — the library retries with the nonce |
| Everything 403s after switching account | calls are still using the previous WebID | pass the new WebID; 403 rather than 401 is the tell |

## Under the hood

Authentication is where a person's identity — a WebID — becomes a set of credentials this library
can put on an HTTP request. It implements Solid-OIDC: the user authenticates at their own identity
provider in a browser tab, the library exchanges the result for tokens, and every subsequent
request carries an access token plus a DPoP proof bound to a key that never leaves the device. The
library holds several such identities at once and keeps each one's tokens, keys and profile
separate.

This is also the part of the library where a fault costs a user the session. Read the part
**Failure behaviour** below before you change it.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>


Authentication writes nothing to a pod. It **reads** the WebID profile document, and what it needs
from it is small:

```turtle
@prefix solid: <http://www.w3.org/ns/solid/terms#> .
@prefix pim:   <http://www.w3.org/ns/pim/space#> .
@prefix foaf:  <http://xmlns.com/foaf/0.1/> .

<https://alice.solidcommunity.net/profile/card#me>
    solid:oidcIssuer  <https://solidcommunity.net> ;
    pim:storage       <https://alice.solidcommunity.net/> ;
    foaf:name         "Alice" .
```

`solid:oidcIssuer` is the only field authentication strictly requires: it names who is allowed to
issue tokens for this WebID, and it is what makes a WebID self-describing rather than tied to a
directory. `pim:storage` is read at the same time because every later feature needs it.

The profile document is fetched with `readPublic` — an unauthenticated read — when it belongs to
somebody else. That is not an optimisation: several identity providers answer an *authenticated*
read of a third party's profile with 401, so an authenticated fetch is strictly worse.

Everything else lives on the device: tokens, the DPoP key pair, the account list, and each session's
error state. The keys are in the Android Keystore, or in the Secure Enclave and the Keychain of iOS. The
library never publishes a device's key or its session state to the pod.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>


There are two interfaces in the module `auth`. `SolidAccounts` has all that needs no browser, and it is the
same on both platforms. `Authenticator` extends it on each platform and adds
the sign-in. Both initialise **asynchronously**, which shapes how you must call them.

| Member | Notes |
|---|---|
| `activeWebIdFlow`, `activeProfileFlow` | The current identity |
| `loggedInProfilesFlow`, `expiredProfilesFlow` | The two lists an account switcher needs |
| `getActiveWebId()` | **Suspending**, and it awaits initialisation. This is the one to call first. |
| `isUserAuthorized()` | Synchronous, and only accurate *after* initialisation has completed |
| `createAuthenticationIntent(webId, oidcIssuer, appName, redirectUri, clientId)` | Android. Suspending; returns the browser intent plus an optional error |
| `submitAuthorizationResponse(intent)` | Android. Completes the code exchange, returns the WebID |
| `getTerminationSessionIntent(webId, logoutRedirectUrl)` | Android. The page that ends the session at the provider |
| `signIn(webId, oidcIssuer, appName, redirectUri, clientId)` | iOS. Opens the browser, waits for the user, returns the WebID |
| `terminateSession(webId, logoutRedirectUrl)` | iOS. Opens the page that ends the session at the provider |
| `setActiveWebId`, `removeProfile`, `removeAllProfiles` | Switching and sign-out |
| `hasValidToken(webId, forceRefresh)` | From `SolidSession`: ensures a usable token, reports availability |
| `authHeaders(webId, method, uri)` | From `SolidSession`: the token plus a DPoP proof bound to this request |
| `updateDPoPNonce(webId, uri, nonce)` | Stores a server-issued DPoP nonce per origin |

Consumers should not call `isUserAuthorized()` synchronously as an initial value at startup: it
returns `false` before initialisation completes, which routes a signed-in user to a login screen.
Await `getActiveWebId()` first.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>


#### First login

`SignIn` does these steps in the same way on both platforms. The platform only opens the browser.

1. `SignIn.begin` reads the discovery document of the issuer. If the app has no `clientId`, it registers
   the app at the provider. It then builds the address of the authorization page, with a PKCE challenge.
2. The platform opens this address. Android uses an AppAuth intent, and iOS uses
   `ASWebAuthenticationSession`. The user authenticates at their provider.
3. The provider sends the user to the redirect URI. On Android, this address must land on AppAuth's
   `RedirectUriReceiverActivity`. On iOS, the browser sheet waits for it.
4. `SignIn.finish` exchanges the code for tokens (`OidcClient`). It makes a DPoP key for the account, and
   the token request has a proof with this key.
5. `IdTokenVerifier` validates the ID token against the issuer's JWKS — signature, issuer,
   audience, expiry, nonce — and extracts the WebID.
6. The library reads the profile of the WebID, and it checks that the profile names this issuer. It then
   stores the account with its tokens and the name of its key.

The redirect URI must appear **verbatim** in the hosted Client ID Document's `redirect_uris`.
Providers compare it as a string, and a trailing-slash difference is a rejected login.

#### The session seam

`SolidAccounts` extends the public `SolidSession` of the module `http`: three functions —
`hasValidToken`, `authHeaders`, `updateDPoPNonce` — that are everything the transport layer knows about
identity. `SolidHttpClient`, the notification transport and the WebSocket client each take a
`SolidSession`, never the authenticator. A test thus fakes the whole of auth in three methods.

#### Attaching credentials to a request

Every authenticated request goes through `HttpExchange.authenticated` in the module `http`:

1. Build the headers: the access token, plus a DPoP proof signed over this method and URI with
   the origin's current nonce.
2. Send.
3. Store any `DPoP-Nonce` the server returned, keyed by origin, so the next request to that origin
   carries it.
4. If the response is not 401, return it.
5. Otherwise classify the challenge and decide — see below.

The loop runs at most `MAX_AUTH_ATTEMPTS` (3) times.

A proof names the address of its request, and servers do not agree on its form. The Community Solid Server
compares it with an address in which each special character of a name has an escape. Other servers compare
it with the address of the request. For a name with such a character, the library tries the second form
after a 401, and it remembers for each server which form works.

#### Refresh

`TokenRefreshCoordinator` owns the machinery; `RefreshPolicy` owns every decision (expiry lead
time, result coalescing, the forced-refresh cooldown, 429 backoff windows), so the policy is
unit-tested on a fake clock without a token endpoint in sight.

A refresh runs as a **single flight on the coordinator's own scope**: concurrent callers for one
WebID share one `Deferred`, and cancelling a caller cancels only its await — the rotation itself
completes and persists regardless. This is structural, not conventional: the old design ran the
rotation on the caller's cancellable coroutine and survived only by remembering `NonCancellable`
at the right places; a UI flow tearing down mid-POST once lost a rotated refresh token that way,
re-sent the spent one, and cost the whole grant family. `TokenRefreshCoordinatorTest` pins all
three properties: caller cancellation does not lose the rotation, N callers spend the token
once, and a just-completed result is coalesced instead of re-fetched.

A sign-in and a sign-out wait for an active refresh of the same account, and they win over its result.

What a session *is* at any moment is decided in exactly one place: `SessionState`
(`Active | NeedsReauth(reason) | Revoked`), deliberately blind to whether the login ever
completed — a revoked grant stays revoked no matter how partial the profile around it is. The
logged-in and expired account flows, the dead-session gate and the active-account reconciler are
all projections of it.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>


#### A 401 is two different answers wearing one status code

This is the single most important behaviour in the library, because getting it wrong destroys
sessions rather than merely failing a request.

A 401 can mean *"your token is stale"* or *"you may not have this"*. Only the first is worth a
refresh. When the library treated every 401 as expiry, an ordinary cross-pod read of a resource
the user was not authorized for produced refresh traffic; a screen doing several such reads
produced a burst; the burst hit provider rate limits; and on providers that revoke an entire
refresh-token family when a token appears to be replayed, the whole session died — from an
operation that was never supposed to touch the identity provider at all.

`AuthChallenge` classifies the `WWW-Authenticate` header into four cases:

| Case | Recognised by | What happens |
|---|---|---|
| `NonceStale` | `use_dpop_nonce`, without a token error | Retry with the nonce the server just gave us. **No refresh.** |
| `TokenExpired` | `invalid_token` or `expired_token` | Refresh. The server named the token. |
| `NotAuthorized` | `insufficient_scope` or `invalid_request` | Return the 401. Refreshing cannot change the answer. |
| `Unspecified` | anything else, including no header | Origin decides — see below. |

A nonce challenge that *also* names a bad token is classified as `TokenExpired`, because the
token problem is the one that needs solving.

For `Unspecified`, `warrantsTokenRefresh(requestIsOwnOrigin)` decides by origin: a 401 from the
identity's **own** pod without a machine-readable reason is plausibly expiry and is refreshed; a
401 from **any other** origin is treated as a denial. The reasoning is that a server which meant
"your token expired" would have said so, and refreshing against a foreign pod's silence buys
nothing while costing a round trip to the identity provider. `isOwnOrigin` compares the request's
origin to the WebID's; an unparseable WebID is treated as its own origin, so a malformed identity
degrades to the old, more eager behaviour rather than to no refresh at all.

Both outcomes are reported through the `Telemetry` sink — one line for "kept as authorization
outcome", one for "forced refresh" — each carrying the origin and a truncated header, so a session
death can be reconstructed from a report without logging credentials.

#### Sessions that were never refreshable

Some providers issue a refresh token only when the user ticks a "remember me" box. Without one the
session simply ends when the access token expires, and no amount of correct refresh logic saves
it. The library records this at login so a consumer can say something truthful instead of
"logged out unexpectedly".

#### Expiry is a state, not an error

A session that cannot be refreshed moves from `loggedInProfilesFlow` to `expiredProfilesFlow`,
carrying a `sessionError`. The account remains known. This matters because dropping the account
would also drop everything scoped to it on the device, including work the user has queued but not
yet synced.

#### Keystore and store failures

The first two paragraphs are about Android. The DPoP key lives in the Android Keystore, which can drop
keys — after certain device state changes, the key a session was bound to is simply gone. The library treats a decrypt failure of
the profile store as transient and strike-counted rather than as corruption, because wiping on the
first failure turned a recoverable hiccup into a forced re-login for every account.

When corruption is finally conceded, the store is **quarantined, never wiped**: the unreadable
file is copied aside as `profiles.json.quarantined.<timestamp>` before an empty store replaces
it, the event is reported as `store_quarantined`, and the user is asked to sign in again — with
the original bytes preserved for recovery instead of destroyed (`DataStoreSessionStore`, pinned by
`DataStoreSessionStoreTest`). The report never shows text of the file.

On iOS, each account is a secret of its own in the Keychain (`KeychainSessionStore`). An account that the
library cannot read does not stop the others, and it stays in the Keychain. The library reports it, and the
user signs in again.

Account reads are **store-first by construction**: `ProfileManager` persists every mutation and
publishes it to its in-memory state inside one write lock, and every flow and synchronous getter
projects from that state. There is no cached flow lagging a write and no read-your-writes
overlay compensating for one — the design that let a stale emission silently switch the active
account is gone rather than patched.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>


- **`Telemetry`** is the seam for observability: a consumer installs a sink, and the library
  reports auth events into it without depending on any analytics SDK. This is how the app's
  Firebase reporting works without the library knowing Firebase exists.
- **`SolidAccounts` and `Authenticator` are interfaces**, with `getInstance(...)` factories. Consumers
  depend on the interface; the app wraps it once more in its own `AuthRepository` so a library-side change
  to the auth surface has exactly one adaptation point.
- **Three internal ports hold the platform code**: `ProofKeyStore` (the keys), `SessionStore` (the
  accounts) and, on iOS, `SignInBrowser` (the page of the provider). A new platform needs only these.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>


`AuthChallengeTest` is the
file to read before changing refresh behaviour, because it encodes decisions rather than mechanics:

- a nonce challenge is not an expiry;
- a nonce challenge that also names a bad token still refreshes;
- a named token problem refreshes wherever it happens;
- an authorization problem never refreshes;
- a bare 401 from a foreign pod is a denial — the case that produced the refresh storm, and the
  assertion carries that sentence as its failure message;
- a bare 401 from the identity's own pod still refreshes;
- a missing header is `Unspecified`, not an error;
- an unparseable identity is treated as its own origin.

`TokenRefreshCoordinatorTest` covers the serialization and terminal-failure behaviour. `SignInTest` runs
each step of the sign-in against `FakeProvider`, an OpenID provider inside the test. All of these tests run
on the JVM and on iOS. `StoredSessionGoldenTest` proves that an update of the library keeps the sessions of
version 0.8.1 on Android.

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>


- [Solid-OIDC](https://solidproject.org/TR/oidc) and the
  [Solid-OIDC Primer](https://solidproject.org/TR/oidc-primer) — the mechanism implemented.
- [RFC 9449 — DPoP](https://datatracker.ietf.org/doc/html/rfc9449) — proof-of-possession. The
  library implements the nonce flow, including the `use_dpop_nonce` retry described above.
- [RFC 7636 — PKCE](https://datatracker.ietf.org/doc/html/rfc7636) and
  [RFC 7591 — client registration](https://datatracker.ietf.org/doc/html/rfc7591) — the first login.
- [RFC 9207 — issuer in the redirect](https://datatracker.ietf.org/doc/html/rfc9207) — the check that the
  redirect comes from the provider that the app asked.
- [RFC 6749 — OAuth 2.0](https://datatracker.ietf.org/doc/html/rfc6749) and
  [RFC 6750](https://datatracker.ietf.org/doc/html/rfc6750) — the `WWW-Authenticate` error codes
  `AuthChallenge` parses.
- [Solid WebID Profile](https://solid.github.io/webid-profile/) — the profile fields read.
- [Solid Security Considerations](https://solid.github.io/security-considerations/) — the threat
  model behind never trusting a self-described actor.
- [HTTPSig for Solid](https://solid.github.io/httpsig/) — **not implemented.** Solid-OIDC with
  DPoP is the only mechanism supported. Named here so a reader can tell a decision from an
  omission.


</details>