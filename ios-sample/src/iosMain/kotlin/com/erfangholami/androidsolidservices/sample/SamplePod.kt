package com.erfangholami.androidsolidservices.sample

import com.erfangholami.androidsolidservices.api.auth.Authenticator
import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import platform.Foundation.NSURL

/** What the sample does with the library. A failure of a step is a `SolidResultException`. */
internal class SamplePod {

    private val authenticator = Authenticator.getInstance()
    private val resources = SolidResourceManager.getInstance(authenticator)

    /** Returns the WebID of the user who is signed in, or `null`. */
    suspend fun user(): String? = authenticator.getActiveWebId()

    /** Opens the page of the provider. Returns the WebID of the user, or `null` when the user closed the page. */
    suspend fun signIn(provider: String): String? =
        authenticator.signIn(oidcIssuer = provider, appName = "Solid sample", redirectUri = REDIRECT).getOrThrow()

    /** Opens the page that ends the session at the provider. Then removes the account from this device. */
    suspend fun signOut(webId: String) {
        authenticator.terminateSession(webId, logoutRedirectUrl = REDIRECT)
        authenticator.removeProfile(webId)
    }

    /** Returns the addresses of the resources in the root container of the pod. */
    suspend fun content(webId: String): List<String> =
        resources.listContainer(webId, storageOf(webId)).getOrThrow().map { it.identifier }

    /** Writes [text] into a file in the root container of the pod. */
    suspend fun write(webId: String, text: String) {
        resources.putRaw(webId, storageOf(webId) + "ios-sample.txt", "text/plain", text.encodeToByteArray()).getOrThrow()
    }

    /**
     * Returns the address of the pod. The profile can name it. If it does not, the Solid Protocol tells the app
     * to look at each container above the profile, until one says that it is a storage.
     */
    private suspend fun storageOf(webId: String): String =
        authenticator.getProfile(webId).webId?.getStorages()?.firstOrNull()
            ?: containersAbove(webId.substringBefore('#')).first { resources.head(webId, it).getOrNull()?.isStorage == true }

    private fun containersAbove(address: String): Sequence<String> =
        generateSequence(NSURL(string = address).URLByDeletingLastPathComponent) { url ->
            url.URLByDeletingLastPathComponent.takeIf { url.path != "/" }
        }.mapNotNull { it.absoluteString }

    private companion object {
        const val REDIRECT = "com.erfangholami.androidsolidservices.sample:/callback"
    }
}
