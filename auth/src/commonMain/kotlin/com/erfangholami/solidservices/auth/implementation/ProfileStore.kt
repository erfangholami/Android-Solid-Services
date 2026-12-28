package com.erfangholami.solidservices.auth.implementation

import com.erfangholami.solidservices.auth.Profile

/** The accounts, as the refresh of tokens sees them. */
internal interface ProfileStore {

    fun getProfileOrNull(webId: String): Profile?

    /** Replaces the data of an account. Does nothing when the account is not there any more. */
    suspend fun updateProfile(webId: String, profile: Profile)
}
