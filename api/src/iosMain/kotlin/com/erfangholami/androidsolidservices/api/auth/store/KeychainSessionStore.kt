package com.erfangholami.androidsolidservices.api.auth.store

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.api.auth.ProfileSerializer
import com.erfangholami.androidsolidservices.api.auth.implementation.Keychain
import com.erfangholami.androidsolidservices.api.auth.implementation.KeychainException
import com.erfangholami.androidsolidservices.api.auth.implementation.KeychainProofKeys
import com.erfangholami.androidsolidservices.api.auth.implementation.SessionStore
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

/**
 * The sessions in the Keychain of iOS. Each account has a secret of its own.
 *
 * @param keys the keys of the sessions.
 * @param installation says whether this installation of the app used the store before.
 * @param service the name that all secrets of this object share.
 */
internal class KeychainSessionStore(
    private val keys: KeychainProofKeys,
    private val installation: InstallationMarker = InstallationMarker(),
    private val service: String = SERVICE,
) : SessionStore {

    /** Waits for the first unlock of the device after a restart, because before it nobody can read the Keychain. */
    override suspend fun profiles(): ProfileList {
        while (true) {
            try {
                forgetEarlierInstallation()
                return ProfileList(Keychain.secrets(service).mapNotNull { (webId, text) -> read(text)?.let { webId to it } }.toMap())
            } catch (e: KeychainException) {
                if (!e.isLocked) throw e
            }
            delay(PAUSE)
        }
    }

    override suspend fun writeProfile(webId: String, profile: Profile): Unit =
        Keychain.writeSecret(service, webId, Json.encodeToString(ProfileSerializer, profile))

    override suspend fun removeProfile(webId: String): Unit = Keychain.deleteSecrets(service, webId)

    override suspend fun removeAllProfiles(): Unit = Keychain.deleteSecrets(service)

    override suspend fun activeWebId(): String? = Keychain.secrets("$service.$ACTIVE")[ACTIVE]

    override suspend fun setActiveWebId(webId: String?): Unit =
        if (webId != null) Keychain.writeSecret("$service.$ACTIVE", ACTIVE, webId) else Keychain.deleteSecrets("$service.$ACTIVE")

    /** Deletes the sessions of an app that the user deleted: iOS deletes its files, but not its secrets. */
    private fun forgetEarlierInstallation() {
        if (installation.exists()) return
        Keychain.deleteSecrets(service)
        Keychain.deleteSecrets("$service.$ACTIVE")
        keys.deleteAll()
        installation.create()
    }

    /** Returns `null` for a secret that nobody can read. It stays where it is until the user signs in again. */
    private fun read(text: String): Profile? = try {
        Json.decodeFromString(ProfileSerializer, text)
    } catch (e: IllegalArgumentException) {
        val type = e::class.simpleName
        PlatformLog.error(TAG, "The library cannot read the session of an account ($type). The user must sign in again.")
        Telemetry.recordException(
            SerializationException("The session of an account is not readable ($type)."),
            TelemetryAttribute.OPERATION to "solid.auth.profile_store",
            "auth_error" to "store_corrupt",
        )
        null
    }

    private companion object {
        const val TAG = "Authenticator"
        const val SERVICE = "com.erfangholami.androidsolidservices.sessions"
        const val ACTIVE = "active"
        val PAUSE = 1.seconds
    }
}
