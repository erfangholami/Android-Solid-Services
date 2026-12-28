package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileList

/** Keeps the sessions of all accounts after the app ends. */
internal interface SessionStore {

    /** Returns all sessions. Throws when the platform cannot read them now. A later call can have success. */
    suspend fun profiles(): ProfileList

    suspend fun writeProfile(webId: String, profile: Profile)

    suspend fun removeProfile(webId: String)

    suspend fun removeAllProfiles()

    /** Returns the WebID of the account that the user selected, or `null` when there is none. */
    suspend fun activeWebId(): String?

    suspend fun setActiveWebId(webId: String?)
}
