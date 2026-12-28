package com.erfangholami.androidsolidservices.api.auth.store

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.api.auth.implementation.SessionStore
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * The sessions in the files of the app.
 *
 * The names of the files are a contract with the versions before this class. A process can have only one
 * object of this class at a time.
 *
 * @param scope writes the files.
 */
internal class DataStoreSessionStore(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : SessionStore {

    private val profilesFile = context.dataStoreFile("profiles.json")

    private val profiles = DataStoreFactory.create(
        serializer = ProfileListSerializer(File(context.filesDir, "profile_store_read_failures")),
        corruptionHandler = ReplaceFileCorruptionHandler(::startAgain),
        scope = scope,
        produceFile = { profilesFile },
    )

    private val preferences = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("user_preferences")
    }

    override suspend fun profiles(): ProfileList = profiles.data.first()

    override suspend fun writeProfile(webId: String, profile: Profile) {
        profiles.updateData { ProfileList(it.profiles + (webId to profile)) }
    }

    override suspend fun removeProfile(webId: String) {
        profiles.updateData { ProfileList(it.profiles - webId) }
    }

    override suspend fun removeAllProfiles() {
        profiles.updateData { ProfileList() }
    }

    override suspend fun activeWebId(): String? = preferences.data.first()[ACTIVE_WEB_ID]

    override suspend fun setActiveWebId(webId: String?) {
        preferences.edit { if (webId != null) it[ACTIVE_WEB_ID] = webId else it.remove(ACTIVE_WEB_ID) }
    }

    /** Keeps a copy of the file that nobody can read, and starts without an account. */
    private fun startAgain(cause: CorruptionException): ProfileList {
        val copy = File(profilesFile.parentFile, "${profilesFile.name}.quarantined.${System.currentTimeMillis()}")
        val isPreserved = runCatching { profilesFile.copyTo(copy, overwrite = true) }.isSuccess
        Telemetry.recordException(
            cause,
            TelemetryAttribute.OPERATION to "solid.auth.profile_store",
            "auth_error" to "store_quarantined",
            "preserved" to isPreserved.toString(),
        )
        PlatformLog.error(
            TAG,
            "Profile store unreadable; the original was set aside as ${if (isPreserved) copy.name else "(copy failed)"} " +
                "and every account must sign in again",
            cause,
        )
        return ProfileList()
    }

    private companion object {
        const val TAG = "Authenticator"
        val ACTIVE_WEB_ID = stringPreferencesKey("active_web_id")
    }
}
