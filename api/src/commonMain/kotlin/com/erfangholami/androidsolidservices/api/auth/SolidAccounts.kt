package com.erfangholami.androidsolidservices.api.auth

import com.erfangholami.androidsolidservices.shared.model.profile.SolidAccount
import kotlinx.coroutines.flow.StateFlow

/**
 * The accounts of the users who signed in on this device.
 *
 * Each user has a WebID as the name of the account. More than one user can be signed in at the same time.
 * The user of the app selects one of them as the active account.
 *
 * The code that all platforms share uses this interface. The sign-in itself needs a browser, thus it is in
 * the `Authenticator` of each platform, which is also a [SolidAccounts].
 */
public interface SolidAccounts : SolidSession {

    /** Emits the currently active [SolidAccount], or `null` if no user is active. */
    public val activeProfileFlow: StateFlow<SolidAccount?>

    /** Emits the list of all currently signed-in accounts (excluding expired sessions). */
    public val loggedInProfilesFlow: StateFlow<List<SolidAccount>>

    /**
     * Emits accounts that were signed in but whose session has terminally expired — the provider
     * rejected the refresh token (e.g. `invalid_grant` after a server-side session timeout), so
     * they no longer appear in [loggedInProfilesFlow]. Their local state is retained: signing in
     * again with the same WebID restores the account in place. [SolidAccount.sessionError]
     * carries the recorded reason, and [SolidAccount.isAuthorized] is `false`.
     */
    public val expiredProfilesFlow: StateFlow<List<SolidAccount>>

    /** Emits `true` when at least one user is fully authorized. */
    public val isAuthorizedFlow: StateFlow<Boolean>

    /** Emits the WebID of the active user, or `null` if no user is active. */
    public val activeWebIdFlow: StateFlow<String?>

    /** Returns `true` if at least one user is fully authorized. */
    public fun isUserAuthorized(): Boolean

    /** Returns all currently signed-in accounts. */
    public fun getAllLoggedInProfiles(): List<SolidAccount>

    /** Returns the account for [webId]. Throws if not found. */
    public fun getProfile(webId: String): SolidAccount

    /** Returns the currently active account. Throws if no user is active. */
    public fun getActiveProfile(): SolidAccount

    /**
     * Re-fetches the WebID profile document for [webId] from the pod and
     * persists the refreshed [com.erfangholami.androidsolidservices.shared.model.profile.WebId]
     * into the stored account, leaving its auth state and user info untouched.
     *
     * Use this after writing changes to a user's own WebID document (e.g. an
     * in-app profile edit) so the cached account — and every flow derived from
     * it ([activeProfileFlow], [loggedInProfilesFlow]) — reflects the new data
     * without requiring the user to sign out and back in.
     *
     * @param webId The WebID of an authorized, signed-in user.
     * @return The updated [SolidAccount].
     */
    public suspend fun reloadProfile(webId: String): SolidAccount

    /** Returns the WebID of the active user, or `null` if no user is active. */
    public suspend fun getActiveWebId(): String?

    /** Sets the active user to [webId]. */
    public suspend fun setActiveWebId(webId: String)

    /** Removes the profile for [webId] and signs that user out. */
    public suspend fun removeProfile(webId: String)

    /** Signs out all users and removes all stored profiles. */
    public suspend fun removeAllProfiles()
}
