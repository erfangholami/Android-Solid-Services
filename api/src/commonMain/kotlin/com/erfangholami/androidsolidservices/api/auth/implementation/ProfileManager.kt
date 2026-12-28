package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.shared.model.profile.SolidAccount
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.milliseconds

/**
 * The accounts of this device. It is the only class that reads and writes the [store].
 *
 * A change goes to the store first, and then to the flows and the getters. Thus they never show an account
 * that is gone after the next start of the app. [SessionState] decides which accounts are signed in.
 *
 * @param scope runs the first read of the store, and lives as long as the app.
 */
internal class ProfileManager(
    private val store: SessionStore,
    scope: CoroutineScope,
) : ProfileStore {

    private val isReady = CompletableDeferred<Unit>()
    private val writeMutex = Mutex()

    private val profilesState = MutableStateFlow(ProfileList())
    private val activeState = MutableStateFlow<String?>(null)

    val activeWebIdFlow: StateFlow<String?> = activeState.asStateFlow()

    val activeAccountFlow: StateFlow<SolidAccount?> =
        combine(profilesState, activeState) { all, active -> active?.let { all.profiles[it] }?.toAccount() }
            .stateIn(scope, SharingStarted.Eagerly, null)

    val loggedInAccountsFlow: StateFlow<List<SolidAccount>> =
        accountsWhere { it.isUsable }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    val expiredAccountsFlow: StateFlow<List<SolidAccount>> =
        accountsWhere { SessionState.of(it).isExpired && it.isComplete }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val isAuthorizedFlow: StateFlow<Boolean> =
        loggedInAccountsFlow.map { it.isNotEmpty() }.stateIn(scope, SharingStarted.Eagerly, false)

    init {
        scope.launch {
            load()
            isReady.complete(Unit)
            combine(profilesState, activeState, ::Pair).collect { reconcileActiveWebId() }
        }
    }

    suspend fun awaitInit(): Unit = isReady.await()

    fun isUserAuthorized(): Boolean = getAllLoggedInProfiles().isNotEmpty()

    fun getAllLoggedInProfiles(): List<Profile> = loadedProfiles().values.filter { it.isUsable }

    fun getAllProfiles(): Collection<Profile> = loadedProfiles().values

    fun getActiveWebId(): String? {
        loadedProfiles()
        return activeState.value
    }

    override fun getProfileOrNull(webId: String): Profile? = loadedProfiles()[webId]

    fun getProfile(webId: String): Profile =
        getProfileOrNull(webId) ?: throw NoSuchElementException("No profile found for WebID: $webId")

    fun getActiveProfile(): Profile {
        val active = getActiveWebId()?.let { getProfileOrNull(it) }?.takeIf { it.isUsable }
        return active
            ?: getAllLoggedInProfiles().firstOrNull()
            ?: throw NoSuchElementException("No authorized profiles exist.")
    }

    /** Stores the account of a user who signed in. */
    suspend fun writeProfile(webId: String, profile: Profile): Unit = writeMutex.withLock {
        store.writeProfile(webId, profile)
        publish(webId, profile)
    }

    /**
     * Shows the new data also when the store does not take it. After a refresh the provider accepts only the
     * new tokens. Thus the account works on, and the next refresh writes it again.
     */
    override suspend fun updateProfile(webId: String, profile: Profile): Unit = writeMutex.withLock {
        if (webId in profilesState.value.profiles) {
            publish(webId, profile)
            store.writeProfile(webId, profile)
        }
    }

    suspend fun removeProfile(webId: String): Unit = writeMutex.withLock {
        store.removeProfile(webId)
        profilesState.value = ProfileList(profilesState.value.profiles - webId)
        if (activeState.value == webId) writeActiveWebId(firstUsable(profilesState.value))
    }

    suspend fun removeAllProfiles(): Unit = writeMutex.withLock {
        store.removeAllProfiles()
        profilesState.value = ProfileList()
        writeActiveWebId(null)
    }

    suspend fun setActiveWebId(webId: String) {
        require(getProfileOrNull(webId)?.isUsable == true) {
            "Cannot set active account: profile for $webId is not authorized or incomplete."
        }
        writeMutex.withLock { writeActiveWebId(webId) }
    }

    private suspend fun load() {
        try {
            profilesState.value = reading("profiles") { store.profiles() }
            activeState.value = reading("active-webid") { store.activeWebId() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlatformLog.error(TAG, "Profile store unreadable at init after retries; starting empty (file kept)", e)
            Telemetry.recordException(
                e,
                TelemetryAttribute.OPERATION to "solid.auth.profile_store",
                "auth_error" to "store_init_failed",
            )
        }
    }

    private suspend fun <T> reading(label: String, read: suspend () -> T): T {
        repeat(STORE_READ_RETRIES) { attempt ->
            try {
                return read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val type = e::class.simpleName
                PlatformLog.warning(
                    TAG,
                    "Profile store read failed for $label (attempt ${attempt + 1}/$STORE_READ_RETRIES, $type); retrying",
                )
            }
            delay(minOf(FIRST_PAUSE_MS shl attempt, LONGEST_PAUSE_MS).milliseconds)
        }
        return read()
    }

    /**
     * Selects a different account when the active one cannot work any more. It looks at the accounts only
     * after it has the lock, because an account can go while it waits.
     */
    private suspend fun reconcileActiveWebId(): Unit = writeMutex.withLock {
        val all = profilesState.value
        val active = activeState.value
        if (active != null && all.profiles[active]?.isUsable == true) return
        val fallback = firstUsable(all)
        if (fallback == null && (active == null || active in all.profiles)) return
        val change = if (fallback != null) "moved" else "cleared"
        Telemetry.log("solid.auth reconciler $change active (profiles=${all.profiles.size})")
        writeActiveWebId(fallback)
    }

    private fun firstUsable(all: ProfileList): String? = all.profiles.entries.firstOrNull { it.value.isUsable }?.key

    private suspend fun writeActiveWebId(webId: String?) {
        store.setActiveWebId(webId)
        activeState.value = webId
    }

    private fun publish(webId: String, profile: Profile) {
        profilesState.value = ProfileList(profilesState.value.profiles + (webId to profile))
    }

    private fun loadedProfiles(): Map<String, Profile> {
        if (!isReady.isCompleted) runBlocking { isReady.await() }
        return profilesState.value.profiles
    }

    private fun accountsWhere(condition: (Profile) -> Boolean): Flow<List<SolidAccount>> =
        profilesState.map { all -> all.profiles.values.filter(condition).map { it.toAccount() } }

    private companion object {
        const val TAG = "Authenticator"
        const val STORE_READ_RETRIES = 6
        const val FIRST_PAUSE_MS = 500L
        const val LONGEST_PAUSE_MS = 15_000L
    }
}
