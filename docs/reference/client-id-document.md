---
title: Client ID Document
description: Give your app a permanent identity at each pod provider, thus the sessions of your users do not end without a reason.
---

# Client ID Document

This page is for an app that [signs in itself](../build/auth.md). An app that uses Solid Share does not need it.

Each app needs an identity at the provider of a user. Without a Client ID Document, the library registers your app at
each provider on its own. This needs no work from you. But a provider can delete this registration after some time.
Then the session of the user ends too, and the user must sign in again.

A **Client ID Document** is better. It is a small JSON-LD file on your website, and its address is the identity of
your app. It does not end, it needs no secret, and the provider can show the name and the logo of your app.

You decide: without a `clientId`, the library continues to register your app itself.

## 1. Write the document

Take [`example-client-id.jsonld`](./example-client-id.jsonld), and write your own values into it:

```json
{
  "@context": ["https://www.w3.org/ns/solid/oidc-context.jsonld"],
  "client_id": "https://example.org/solid/client-id.jsonld",
  "client_name": "My Solid App",
  "redirect_uris": ["com.example.myapp:/oauth2redirect"],
  "scope": "openid webid offline_access",
  "grant_types": ["authorization_code", "refresh_token"],
  "response_types": ["code"],
  "token_endpoint_auth_method": "none",
  "application_type": "native"
}
```

These rules come from [Solid-OIDC, Client Identifiers](https://solidproject.org/TR/oidc#clientids):

| Field | Rule |
|-------|-------------|
| `@context` | exactly `https://www.w3.org/ns/solid/oidc-context.jsonld` |
| `client_id` | the `https` address of this file |
| `redirect_uris` | has **exactly** the `redirectUri` that your app uses. If not, the provider refuses the sign-in. |
| `grant_types` | **must have `refresh_token`**. If not, the session ends after some minutes. |
| `scope` | **must have `offline_access`**, for the same reason |
| `token_endpoint_auth_method` | `none`. An app cannot keep a secret. PKCE and DPoP protect the sign-in. |
| `application_type` | `native`: this is an app, and the redirect address can have a scheme of its own |

If your app opens the sign-out page of the provider, add `post_logout_redirect_uris` with the address that
closes this page. Without it, a provider can refuse the page: the Community Solid Server then answers with
HTTP 400. The [Solid-OIDC context](https://www.w3.org/ns/solid/oidc-context.jsonld) does not define this
term, thus a provider that reads the document as JSON-LD drops it without an error. The Community Solid
Server reads the document as plain JSON, and there it works.

## 2. Put it on your website

- Use a **public `https` address that never changes**. This address is the identity of your app.
- The server must send it with **`Content-Type: application/ld+json`**. Some providers refuse other types.
- Each web server can do this. GitHub Pages does it for each file with the ending `.jsonld`. This project has
  [a document there](https://androidsolidservices.erfangholami.com/client.jsonld) that you can look at.

Check the header before you publish your app:

```sh
curl -sI https://example.org/solid/client-id.jsonld | grep -i content-type
# content-type: application/ld+json
```

The file must be there **before** the first sign-in. The provider reads it during each sign-in, thus a wrong address
stops all of them.

## 3. Use it in your app

Give the address as `clientId`:

=== "Android"

    ```kotlin
    authenticator.createAuthenticationIntent(
        oidcIssuer = issuer,
        appName = "My Solid App",        // not used: the name comes from the document
        redirectUri = "com.example.myapp:/oauth2redirect",
        clientId = "https://example.org/solid/client-id.jsonld",
    )
    ```

=== "iOS"

    ```kotlin
    authenticator.signIn(
        oidcIssuer = issuer,
        appName = "My Solid App",        // not used: the name comes from the document
        redirectUri = "com.example.myapp:/oauth2redirect",
        clientId = "https://example.org/solid/client-id.jsonld",
    )
    ```

This is the only change in your code.

## Which redirect address?

The provider opens the redirect address after the sign-in, and this brings the user back to your app. There are two
kinds:

- **An address with a scheme of your own**, `com.example.myapp:/oauth2redirect`. This is the easy way. But **some
  providers refuse it in a Client ID Document**. Test your app with the providers of your users.
- **An `https` address**, `https://example.org/callback`. All providers accept it, but your website must confirm that
  the address belongs to your app. On Android, this is the file `/.well-known/assetlinks.json`. On iOS, it needs iOS
  17.4, the file `/.well-known/apple-app-site-association` with your app below `webcredentials`, and the entry
  `webcredentials:example.org` in the associated domains of the app.

If one provider refuses your document, leave out the `clientId` for this provider, or use an `https` address.
