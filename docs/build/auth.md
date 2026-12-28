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
rest. It knows OpenID Connect, the DPoP proofs, the nonces and the refresh of the tokens.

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
    val account = signIn.getAccount(webId)      // null when this app has no grant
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
    resources.readStream(account.webId, uri)     // uses the session of this account
    ```

=== "Direct to the pod"

    ```kotlin
    val all = authenticator.getAllLoggedInProfiles()
    authenticator.setActiveWebId(all.first().webId?.getIdentifier().orEmpty())

    // The flows tell your app about each change:
    authenticator.loggedInProfilesFlow.collect { profiles -> render(profiles) }
    authenticator.expiredProfilesFlow.collect { expired -> promptReauth(expired) }
    ```

### Notice an expired session

The end of a session is a **state**, and not an error. The account stays in the list with a mark. Thus your app
can ask the user to sign in again, and the user loses no data. Until then, each request for this account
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

    authenticator.removeProfile(webId)     // also removes the session from the device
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
    Note over Host: the user selects an account,<br/>and approves or changes the request
    Host->>IdP: authorization request, only for a new account
    IdP-->>Host: code, after the user signs in
    Note over Host: makes a DPoP key for the account<br/>in the Android Keystore
    Host->>IdP: token request + DPoP proof
    IdP-->>Host: access token + refresh token
    Note over Host: checks the ID token, and checks<br/>that the profile names this provider
    Host-->>App: Authorized(webId, grant)

    App->>Host: a call with this webId
    Note over Host: without a grant for this call:<br/>NotPermissionException
    Host->>Pod: request + new DPoP proof
    Pod-->>Host: 200
    Host-->>App: the result, and never a token
```

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| `SolidNotLoggedInException` | this WebID has no session, or its session ended | let the user sign in again |
| `SolidAppNotFoundException` | Solid Share is not installed. The old app Android Solid Services does not count. | offer `Solid.hostInstallIntent(context)` |
| `SolidAppOutdatedException` | Solid Share is too old for this version of `client` | ask the user to update Solid Share, with the same intent |
| `SolidServiceConnectionException` | the connection to Solid Share stopped, and did not come back in time | try again: the client connects again itself |
| `NotPermissionException` | the user did not give this access to your app | ask again with an `AccessRequest`: see [App access](app-access.md) |
| A session ends one time each day | the registration of the app ended. Inrupt deletes it after 24 hours. | make a [Client ID Document](../reference/client-id-document.md), and give its address as `clientId` |
| Each request gives a `403` after a change of the account | the calls still have the old WebID | give the new WebID to each call |

## Under the hood

The sign-in connects a WebID with the credentials for a request. The library uses Solid-OIDC:

1. The user signs in at their own provider, in the browser.
2. The provider gives a code, and the library exchanges it for tokens.
3. Each request has the access token and a DPoP proof. The key of the proof never leaves the device.

The library can have more than one account. Each one has its own tokens, key and profile.

A fault in this part can end the session of a user. Read the part **Failure behaviour** below before you change it.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

The sign-in writes nothing to the pod. It reads these fields of the WebID profile:

```turtle
@prefix solid: <http://www.w3.org/ns/solid/terms#> .
@prefix pim:   <http://www.w3.org/ns/pim/space#> .
@prefix foaf:  <http://xmlns.com/foaf/0.1/> .

<https://alice.solidcommunity.net/profile/card#me>
    solid:oidcIssuer  <https://solidcommunity.net> ;
    pim:storage       <https://alice.solidcommunity.net/> ;
    foaf:name         "Alice" .
```

- `solid:oidcIssuer` is necessary. It names the provider that can make tokens for this WebID.
- `pim:storage` is for the other modules, and they need it later.

The library reads the profile of a different person without the sign-in, with `readPublic`. Some providers answer a request
with a sign-in with `401`, when the profile belongs to a different person.

All other data is on the device: the tokens, the DPoP keys, the list of the accounts, and the state of each session. The keys
are in the Android Keystore, or in the Secure Enclave and the Keychain of iOS. The library never writes them to the pod.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

The module `auth` has two interfaces. `SolidAccounts` has everything that needs no browser, and it is the same on both
platforms. `Authenticator` extends it on each platform, and adds the sign-in. Both read their data after the start of the app,
in the background.

| Member | What it does |
|---|---|
| `activeWebIdFlow`, `activeProfileFlow` | The active account |
| `loggedInProfilesFlow`, `expiredProfilesFlow` | The accounts with a session, and those whose session ended |
| `getActiveWebId()` | Waits until the accounts are there, and gives the active WebID. Call this function first. |
| `isUserAuthorized()` | Tells if a user is signed in. It does not wait. |
| `createAuthenticationIntent(webId, oidcIssuer, appName, redirectUri, clientId)` | Android. Gives the intent for the browser, or a text with the problem |
| `submitAuthorizationResponse(intent)` | Android. Exchanges the code for tokens, and gives the WebID |
| `getTerminationSessionIntent(webId, logoutRedirectUrl)` | Android. The page that ends the session at the provider |
| `signIn(webId, oidcIssuer, appName, redirectUri, clientId)` | iOS. Opens the browser, waits for the user, and gives the WebID |
| `terminateSession(webId, logoutRedirectUrl)` | iOS. Opens the page that ends the session at the provider |
| `setActiveWebId`, `removeProfile`, `removeAllProfiles` | Change the active account, or remove accounts |
| `hasValidToken(webId, forceRefresh)` | From `SolidSession`. Gets new tokens if necessary, and tells if there is a token |
| `authHeaders(webId, method, uri)` | From `SolidSession`. Gives the token and a DPoP proof for one request |
| `updateDPoPNonce(webId, uri, nonce)` | From `SolidSession`. Keeps the nonce of a server |

!!! warning "Call `getActiveWebId()` before `isUserAuthorized()`"
    `isUserAuthorized()` gives `false` until the accounts are there. If your app calls it first, it shows the sign-in to a
    user who is signed in.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### First login

`SignIn` does these steps in the same way on both platforms. The platform only opens the browser.

1. `SignIn.begin` reads the discovery document of the provider. If the app has no `clientId`, it registers
   the app at the provider. It then builds the address of the authorization page, with a PKCE challenge.
2. The platform opens this address. Android uses an AppAuth intent, and iOS uses
   `ASWebAuthenticationSession`. The user signs in at their provider.
3. The provider sends the user to the redirect address. On Android, the activity `RedirectUriReceiverActivity` of
   AppAuth must receive it. On iOS, the browser sheet waits for it.
4. `SignIn.finish` exchanges the code for tokens (`OidcClient`). It makes a DPoP key for the account, and
   the token request has a proof with this key.
5. `IdTokenVerifier` checks the ID token with the public keys of the provider: signature, issuer, audience, times and nonce.
   The token has the WebID.
6. The library reads the profile of the WebID, and it checks that the profile names this provider. It then
   stores the account with its tokens and the name of its key.

The redirect address must be in the `redirect_uris` of the Client ID Document with **exactly** the same characters. One slash
more at the end is enough for the provider to refuse the sign-in.

#### The session

`SolidAccounts` extends `SolidSession` of the module `http`. This interface has three functions: `hasValidToken`, `authHeaders`
and `updateDPoPNonce`. The other modules know only this interface. A test thus needs only an object with three functions, and
no sign-in.

#### Credentials for a request

`HttpExchange.authenticated` in the module `http` sends each request:

1. It makes the headers: the access token, and a DPoP proof for this method, this address and the last nonce of the server.
2. It sends the request.
3. It keeps the header `DPoP-Nonce` of the answer, for the next request to this server.
4. If the status is not 401, it gives the answer to the caller.
5. If the status is 401, it reads the reason. See **Failure behaviour** below.

It makes three attempts at most (`MAX_AUTH_ATTEMPTS`).

A proof names the address of its request, and servers do not agree on its form. The Community Solid Server
compares it with an address in which each special character of a name has an escape. Other servers compare
it with the address of the request. For a name with such a character, the library tries the second form
after a 401. It remembers for each server which form works.

#### Refresh

`RefreshPolicy` makes the decisions, and `TokenRefreshCoordinator` gets the tokens:

- The library gets new tokens 60 seconds before the end of the old ones.
- All callers at the same time wait for the same refresh. For five more seconds, the next callers get its result too.
- After a `401`, there is at most one refresh in 60 seconds.
- After a `429` of the provider, the library waits for the time that the provider names, between 10 seconds and 5 minutes.

A refresh token works only one time. If its answer gets lost, the provider sees the old token again and can end the session.
Thus a refresh does not run in the coroutine of its caller, and the end of a screen does not stop it.

A sign-in and a sign-out wait for an active refresh of the same account, and they win over its result.

`SessionState` is the only place that decides what a session can do: `Active`, `NeedsReauth` or `Revoked`. The lists of the
accounts, the refresh and the active account all use it.

</details>

<details class="info" markdown id="failure-behaviour">
<summary>Failure behaviour</summary>

#### A 401 has two meanings

A `401` can mean "your token is too old" or "you have no access to this". Only the first one needs a refresh.

This difference is important, because many refreshes can end a session. The first versions made a refresh after each `401`. A
screen with resources of other people thus sent many requests to the provider. The provider answered with a limit, saw an old
token again, and ended the session.

`AuthChallenge` reads the header `WWW-Authenticate`:

| Case | The header has | What the library does |
|---|---|---|
| `NonceStale` | `use_dpop_nonce`, and no problem of the token | It tries again with the new nonce, **without a refresh**. |
| `TokenExpired` | `invalid_token` or `expired_token` | It gets new tokens. |
| `NotAuthorized` | `insufficient_scope` or `invalid_request` | It gives the 401 to the caller, because new tokens do not help. |
| `Unspecified` | another text, or there is no header | The server of the request decides, see below. |

When a header has a nonce and also a problem of the token, the case is `TokenExpired`.

For `Unspecified`, the library compares the server of the request with the server of the WebID. On the same server, it gets new
tokens. On a different server, the `401` means "no access": this server would name a token that is too old. If the library
cannot read the address of the WebID, it gets new tokens.

Your `Telemetry` gets one line for each decision, with the server and the first characters of the header. It has no token.

#### A session without a refresh token

Some providers give a refresh token only when the user selects "remember me". Without this token, the session ends with
its access token, frequently after some minutes. The library cannot prevent this. `SolidAccount.hasRefreshToken` tells it to
your app, thus the app can explain it to the user.

#### The end of a session

An account whose session ended goes from `loggedInProfilesFlow` to `expiredProfilesFlow`, with a `sessionError`. The library
does not remove the account. Your app can thus keep its data for this account, for example changes that are not on the pod
yet.

#### Keys and files that nobody can read

**On Android**, the Keystore can lose a key, or not answer for a short time. The library then cannot read the file with the
accounts. It counts these failures:

- After the first and the second one, it keeps the file and tries again, at the latest with the next start of the app.
- After the third one, it makes a copy with the name `profiles.json.quarantined.<time>`, and it starts with an empty list. The
  user must sign in again.

Your `Telemetry` gets an event with the name `store_quarantined`. The event never has text of the file, because the file has
tokens.

**On iOS**, each account is an entry of its own in the Keychain. An account that the library cannot read does not stop the
others. It stays in the Keychain, and the user signs in again.

#### One state

`ProfileManager` first writes a change to the device, and then it changes its state in the memory. All flows and functions read
this state. Thus an old value can never replace a new one.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **`Telemetry`** gives the events of the sign-in to your app. The library needs no analytics SDK for it. See
  [Telemetry](telemetry.md).
- **`SolidAccounts` and `Authenticator` are interfaces.** Put your own class around them. When the library changes, you then
  change only this class.
- **Three internal interfaces have the code of the platform**: `ProofKeyStore` for the keys, `SessionStore` for the accounts,
  and `SignInBrowser` for the page of the provider on iOS. A new platform needs only these.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

Read `AuthChallengeTest` before you change the refresh. It has one test for each decision:

- A question for a nonce is not the end of a token.
- A question for a nonce that also names a bad token needs a refresh.
- A problem of the token needs a refresh on each server.
- A problem of the access never needs a refresh.
- A `401` without a reason needs a refresh only on the server of the WebID.
- A missing header is `Unspecified`, and not an error.

The other tests:

- `TokenRefreshCoordinatorTest`: many callers at the same time, a caller that stops, and the end of a session.
- `SignInTest`: each step of the sign-in with `FakeProvider`, an OpenID provider in the test.
- `StoredSessionGoldenTest`: an update of the library keeps the sessions of version 0.8.1 on Android.
- `DataStoreSessionStoreTest` and `KeychainSessionStoreTest`: the accounts on the device.

The common tests run on the JVM and on iOS.

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

- [Solid-OIDC](https://solidproject.org/TR/oidc) and the
  [Solid-OIDC Primer](https://solidproject.org/TR/oidc-primer): the sign-in.
- [RFC 9449](https://datatracker.ietf.org/doc/html/rfc9449): DPoP, with the nonce of the server.
- [RFC 7636](https://datatracker.ietf.org/doc/html/rfc7636): PKCE.
- [RFC 7591](https://datatracker.ietf.org/doc/html/rfc7591): the registration of an app without a `clientId`.
- [RFC 9207](https://datatracker.ietf.org/doc/html/rfc9207): the redirect comes from the provider that the app asked.
- [RFC 6749](https://datatracker.ietf.org/doc/html/rfc6749) and [RFC 6750](https://datatracker.ietf.org/doc/html/rfc6750): OAuth
  2.0, and the reasons in the header `WWW-Authenticate`.
- [OpenID Connect RP-Initiated Logout](https://openid.net/specs/openid-connect-rpinitiated-1_0.html): the sign-out.
- [Solid WebID Profile](https://solid.github.io/webid-profile/): the fields of the profile.
- [Solid Security Considerations](https://solid.github.io/security-considerations/): the threats.
- [HTTPSig for Solid](https://solid.github.io/httpsig/) is **not in the library**. Solid-OIDC with DPoP is the only way to
  sign in. This is a decision.

</details>
