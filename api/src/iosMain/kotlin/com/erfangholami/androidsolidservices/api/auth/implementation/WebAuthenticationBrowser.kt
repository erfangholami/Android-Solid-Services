package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.rdf.Iri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodeCanceledLogin
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorDomain
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject

/**
 * The browser sheet of iOS. It shares the cookies of Safari, thus a user who is signed in at the provider
 * does not type the password again.
 */
internal class WebAuthenticationBrowser : SignInBrowser {

    override suspend fun open(address: String, redirectUri: String): String? = withContext(Dispatchers.Main) {
        val url = NSURL.URLWithString(address) ?: throw OidcException(description = "The address of the page is not valid.")
        val window = activeWindow() ?: throw OidcException(description = "The app has no window for the page of the provider.")
        Sheet(window).open(url, redirectUri)
    }

    private fun activeWindow(): UIWindow? {
        val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        val scene = scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive } ?: scenes.firstOrNull()
        val windows = scene?.windows.orEmpty().filterIsInstance<UIWindow>()
        return windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull()
    }

    /** One page over [window]. iOS can report its end two times, thus only the first report counts. */
    private class Sheet(private val window: UIWindow) : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {

        suspend fun open(url: NSURL, redirectUri: String): String? {
            val end = CompletableDeferred<String?>()
            val session = sessionFor(url, redirectUri) { redirect, problem ->
                if (problem == null || problem.isClosedByUser()) {
                    end.complete(redirect?.absoluteString)
                } else {
                    end.completeExceptionally(OidcException(description = "iOS cannot show the page: ${problem.localizedDescription}"))
                }
            }
            session.presentationContextProvider = this
            if (!session.start()) end.completeExceptionally(OidcException(description = "iOS does not open the page."))
            return try {
                end.await()
            } catch (e: CancellationException) {
                session.cancel()
                throw e
            }
        }

        override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor = window

        private fun NSError.isClosedByUser(): Boolean =
            domain == ASWebAuthenticationSessionErrorDomain && code == ASWebAuthenticationSessionErrorCodeCanceledLogin

        private fun sessionFor(
            url: NSURL,
            redirectUri: String,
            onEnd: (redirect: NSURL?, problem: NSError?) -> Unit,
        ): ASWebAuthenticationSession {
            val redirect = Iri.parse(redirectUri)
            if (redirect.scheme != "https") return ASWebAuthenticationSession(url, callbackURLScheme = redirect.scheme, completionHandler = onEnd)
            val callback = httpsCallback(redirect.host.orEmpty(), redirect.path)
                ?: throw OidcException(description = "An https address for the redirect needs iOS 17.4 or later.")
            return ASWebAuthenticationSession(url, callback = callback, completionHandler = onEnd)
        }
    }
}
