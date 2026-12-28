---
title: Telemetry
description: The library reports problems and times only to a sink that you install. Without a sink, it reports nothing.
tags:
  - telemetry
  - monitoring
---

# Telemetry

The library can tell you about its problems and about the time of its requests, but it has **no
dependency on a monitoring service**. The module `core` has an interface, and nothing implements it until
your app installs a sink. Without a sink, each report is a call that does nothing.

This is on purpose: Solid Services must not bring Firebase, or another service, into your app. What you
monitor is your decision.

## What you can build

- Reports of problems and times of the library, in the service that you already use.
- The time of real requests to a pod, for each server.
- Nothing. This is the default, and you do nothing for it.

## Setup

You need this only when you want reports. `Telemetry` is in `core`, and each module brings `core`. Implement
`TelemetrySink`, and install it one time at the start of your app:

```kotlin title="YourApplication.kt"
import com.erfangholami.solidservices.core.telemetry.Telemetry

class YourApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.TELEMETRY_ENABLED) {
            Telemetry.install(YourSink())     // (1)!
        }
    }
}
```

1. Use a build flag for this. Solid Share installs its sink only in release builds, thus the work of a developer
   makes no reports.

`Telemetry.uninstall()` removes the sink. Call it when the user takes back their consent.

## Recipes

### Report to your own backend

`TelemetrySink` has five functions. Implement all of them:

```kotlin
class YourSink : TelemetrySink {

    override fun startSpan(name: String): TelemetrySpan = object : TelemetrySpan {
        private val trace = YourTracer.start(name)
        override fun putAttribute(name: String, value: String) = trace.attr(name, value)
        override fun putMetric(name: String, value: Long) = trace.metric(name, value)
        override fun stop() = trace.stop()
    }

    override fun startNetworkSpan(url: String, method: String): TelemetryNetworkSpan =
        object : TelemetryNetworkSpan {
            private val trace = YourTracer.startHttp(url, method)   // (1)!
            override fun setResponseCode(code: Int) = trace.status(code)
            override fun setRequestPayloadSize(bytes: Long) = trace.requestSize(bytes)
            override fun setResponsePayloadSize(bytes: Long) = trace.responseSize(bytes)
            override fun setResponseContentType(contentType: String?) = trace.contentType(contentType)
            override fun putAttribute(name: String, value: String) = trace.attr(name, value)
            override fun stop() = trace.stop()
        }

    override fun recordException(throwable: Throwable, attributes: Map<String, String>) {
        YourCrashReporter.report(throwable, attributes)
    }

    override fun log(message: String) = YourCrashReporter.breadcrumb(message)

    override fun setKey(key: String, value: String) = YourCrashReporter.setTag(key, value)
}
```

1. `url` is only the server, for example `https://alice.solidcommunity.net`. It never has a path, see below.

### Ask the user first { #make-collection-user-consented }

```kotlin
fun onConsentChanged(granted: Boolean) {
    if (granted) Telemetry.install(YourSink()) else Telemetry.uninstall()
}
```

There is only one place where a sink goes in. Thus the consent of the user is one line, and not a flag at
each report.

## What you get, and what you never get

A report about a request names only the server, for example `https://alice.solidcommunity.net`. It never has the path.

!!! danger "The path of a resource tells something about the user"
    The path `/contacts/b1/Person/p3/index.ttl` tells that this person has contacts, and how many. The library removes the
    path before your sink gets the report. Do not add it in your own sink.

These things are never in a report: a WebID, a token, a DPoP proof, the content of a resource, and the name of a resource.

## How it flows

```mermaid
flowchart LR
    A["A call of the library<br/>(read, share, refresh…)"] --> B{"Telemetry:<br/>is there a sink?"}
    B -->|"no, the default"| C["Nothing happens"]
    B -->|"yes"| D["Your TelemetrySink"]
    D --> E["Your service"]
```

A change of the sink works at once, without a new start of the app.

## Errors you'll hit

| What you see | Why | What to do |
|---|---|---|
| Your service has no data | there is no sink, or your app installed it too late | install it in `Application.onCreate` |
| A debug build sends reports | the app installs the sink in each build | use a build flag |
| There are no reports of an app that uses your library | the crash reporter of one app cannot report for another app | this is normal: each app installs its own sink |
| Your service shows paths of a pod | your sink adds them | remove them from your sink, because the library never gives a path |

## Under the hood

A session that ends on the phone of a user leaves no trace for you. The library must thus report some things. But a library
with an analytics SDK gives this SDK to each app, together with all its questions about privacy.

`Telemetry` is one object in `core`. All reports go through it, and nothing receives them until your app installs a sink.
The library does not know the service behind the sink: Firebase, Sentry, OpenTelemetry or a text file.

<details class="info" markdown id="pod-shape">
<summary>Pod shape</summary>

There is none. This part of the library reads nothing from a pod, and writes nothing to it.

</details>

<details class="info" markdown id="public-surface">
<summary>Public surface</summary>

#### `Telemetry`

| Member | What it does |
|---|---|
| `install(sink)`, `uninstall()` | Sets the sink, or removes it. The last sink wins. |
| `isInstalled` | Tells if there is a sink. |
| `startSpan(name)` | Starts to measure the time of some work. Without a sink, the span does nothing. |
| `startNetworkSpan(url, method)` | The same for one request. `url` is only the server: the caller removes the path, the query and the fragment. |
| `recordException(throwable, attributes)` | Reports an error that the library handled. |
| `log(message)` | Adds a line. The service shows these lines together with the next report. |
| `setKey(key, value)` | Adds a value to all next reports. |

You can call each member from each thread, and no member throws. When your sink throws an exception, the library ignores it.
A defect in your sink can thus lose reports, but it cannot stop a sign-in.

#### The spans

- `TelemetrySpan` has `putAttribute`, `putMetric` and `stop`. A second `stop` does nothing.
- `TelemetryNetworkSpan` has `setResponseCode`, `setRequestPayloadSize`, `setResponsePayloadSize`,
  `setResponseContentType`, `putAttribute` and `stop`.

Give only general values as attributes, for example a result or a kind of error. Never give a WebID, a path or a token,
because the sink sends the attributes to a service.

#### `traced` and the names

`traced(name) { … }` runs your code in a span. It sets `outcome` to `success` or `error`, reports an exception, and stops the
span. The library does not use it, because the results of its own spans have more values.

`TelemetryAttribute` has the names of the attributes: `outcome`, `span`, `operation`, `calling_app`, `error_type`, `host` and
`method`. They stay the same between versions, thus you can use them in your dashboards.

</details>

<details class="info" markdown id="how-it-flows">
<summary>How it flows</summary>

#### Installing a sink

Your app calls `Telemetry.install(sink)` in `Application.onCreate`. Solid Share is an example for both ways:

- The version for Google Play installs a sink for Firebase in its release builds.
- The version for F-Droid installs none, thus the library reports nothing. F-Droid marks an app that sends reports without a
  question to the user.

#### What the sink then gets

- **Each request to a pod** is a network span: the server, the method, the sizes, the status and the content type. The span
  also ends when the connection breaks.
- **Each sign-in and each refresh** is a span: `solid_auth_login` and `solid_auth_refresh`.
- **Each error that the library handled** comes through `recordException`, with the attribute `operation`.
- **The app that called**, in a host such as Solid Share. Each call of another app first sets `calling_app` to the package name
  of that app.

</details>

<details class="info" markdown id="what-is-reported">
<summary>What is reported</summary>

All spans:

| Span | Attributes and values | File |
|---|---|---|
| a network span, for each request | the server, the method, the sizes, the status, the content type | `SolidHttpClient.kt` |
| `solid_auth_login` | `outcome`. After a failure: the `stage` and the `auth_error`. After a success: the host of the provider, and if there is a refresh token. | `SignIn.kt` |
| `solid_auth_refresh` | the host of the provider, `forced`, `outcome` (`success`, `terminal`, `transient`), `rt_rotation` (`rotated`, `reissued_same`, `unrotated`) | `TokenRefreshCoordinator.kt` |
| `solid_ipc_bind` | the service, `outcome`. This is the time until `client` has its connection to Solid Share. | `ServiceConnector.kt` |

The values of `stage` are `token_exchange`, `no_id_token`, `id_token_validation`, `webid_profile`, `issuer_mismatch` and
`storage`.

All reports through `recordException`:

| `operation` | More attributes | When |
|---|---|---|
| `solid.http` | `error_type` | a request failed for a reason that is not the network |
| `solid.auth.refresh` | `auth_error`, the host of the provider | the provider ended the session: `invalid_grant` or `invalid_client` |
| `solid.auth.expiry` | `auth_error`, `reason=no_refresh_token`, the host of the provider | the access token ended, and there is no refresh token |
| `solid.auth.profile_store` | `auth_error`: see below | the library cannot read the accounts on the device |
| `solid.auth.dpop_key` | `auth_error=dpop_key_unrecoverable` | the device has a DPoP key, but does not give it |
| `solid.ipc.bind` | the service | `client` waited ten seconds, and it has no connection to Solid Share |
| `aidl.dispatch` | `error_type`, `calling_app` | an error in the code of a host |
| `aidl.callback` | `error_type`, `callback_method` | the other app cannot receive the answer any more |
| `host.grants.decode` | none | a host cannot read its list of grants. The list is then empty. |

The values of `auth_error` for `solid.auth.profile_store` are:

- `store_init_failed` and `store_corrupt`
- only on Android: `store_decrypt_failed` with the number of `strikes`, `store_quarantined` with `preserved`, and
  `store_key_unrecoverable`

These lines come through `Telemetry.log`:

- **After a `401`:** the library keeps the answer or gets new tokens, with the server and 60 characters of the header. Also: a
  refresh that did not help.
- **Tokens:** the status and the error code of the provider, or that it does not answer. Also: a pause after a `429`, a refresh
  that was not necessary, and a refresh that stopped.
- **Sign-in:** the error code of the provider, and the use of older public keys of the provider.
- **Keys:** a new DPoP key, a key that the device does not delete, and a second attempt to sign. On iOS also: the reason for a
  key outside the Secure Enclave. A key has a random name, and not the WebID.
- **Accounts:** a change of the active account, with the number of accounts.
- **Requests:** a broken connection with the text of its exception, and a request without a session.
- **`client`:** the start and the end of a connection to Solid Share.

Only the host uses `setKey`, for `calling_app`.

</details>

<details class="info" markdown id="what-is-never-reported">
<summary>What is never reported</summary>

This is the most important part. You can check each rule in the code.

- **No token, in no form.** This is true for access tokens, refresh tokens, ID tokens, DPoP proofs and keys. The log of the
  device has a fingerprint of a token (`tokenFp`), and a report does not. `rt_rotation` tells only that a token changed.
- **No complete address.** `telemetryOrigin()` keeps the scheme, the host and the port. It removes the path, the query, the
  fragment and the user name. An address without a host becomes `scheme://unknown`.
- **No WebID.** A report has the host of the provider, or only a number of accounts. The log of the device can have a WebID, and
  this log stays on the device. `calling_app` names an app, and not a person.
- **No long text of a server.** The header `WWW-Authenticate` has a limit of 60 characters. The lines about the sign-in have the
  error code, and not its description.
- **No content of a pod.** A report has the size of an answer, and never the answer. An error of a parser names the line and the
  column, and shows no text of the document. The same is true for the file with the sessions.

!!! note "The text of an exception comes from another place"
    `recordException` gives the exception itself to your sink, with its message. After a refused refresh, the message has the
    description of the provider. After a broken connection, the message can have the name of the server. If this is too much
    for your app, remove the message in your sink.

</details>

<details class="info" markdown id="extension-points">
<summary>Extension points</summary>

- **A new service is one class.** Implement the five functions of `TelemetrySink`. Check the limits of your service, for example
  the length of a name or of a value.
- **Your app asks for the consent.** Nothing is reported before `install`, and nothing after `uninstall`. `isInstalled` helps you
  to show the state in the settings.
- **Your own spans** can use `traced` and the names in `TelemetryAttribute`. Your dashboards then show them next to those of the
  library.
- **Your own host** sets `TelemetryAttribute.CALLING_APP` for each call, as `AidlDispatch` in the module `host` does.

</details>

<details class="info" markdown id="tests">
<summary>Tests</summary>

- `TelemetryTest`: nothing is reported without a sink, the last sink wins, and a sink that throws never stops the library. It
  also has the tests for `traced`.
- `TelemetryOriginTest`: the server is all that stays of an address. There is one test for each part of an address.

</details>

<details class="info" markdown id="specifications">
<summary>Specifications</summary>

There is no specification of Solid for this part, because nothing goes to a pod. These documents are about privacy:

- [Solid Security Considerations](https://solid.github.io/security-considerations/): an address on a pod and a WebID can tell who
  a person is.
- [F-Droid Anti-Features](https://f-droid.org/docs/Anti-Features/): the rules for an app that sends reports.

</details>
