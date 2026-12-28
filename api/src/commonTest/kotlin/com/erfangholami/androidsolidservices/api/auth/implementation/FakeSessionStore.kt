package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.shared.concurrent.Lock
import com.erfangholami.androidsolidservices.shared.concurrent.withLock

/** Sessions in the memory of the test. The store refuses as many calls as [readFailures] and [writeFailures] say. */
internal class FakeSessionStore(
    profiles: Map<String, Profile> = emptyMap(),
    active: String? = null,
) : SessionStore {

    private val lock = Lock()
    private var storedProfiles = profiles
    private var storedActive = active

    var readFailures = 0
    var writeFailures = 0
    var reads = 0

    val written: Map<String, Profile> get() = lock.withLock { storedProfiles }
    val active: String? get() = lock.withLock { storedActive }

    override suspend fun profiles(): ProfileList = lock.withLock {
        reads++
        if (readFailures-- > 0) error("The store is locked.")
        ProfileList(storedProfiles)
    }

    override suspend fun writeProfile(webId: String, profile: Profile): Unit = writing { storedProfiles += webId to profile }

    override suspend fun removeProfile(webId: String): Unit = writing { storedProfiles -= webId }

    override suspend fun removeAllProfiles(): Unit = writing { storedProfiles = emptyMap() }

    override suspend fun activeWebId(): String? = active

    override suspend fun setActiveWebId(webId: String?): Unit = writing { storedActive = webId }

    private fun writing(change: () -> Unit): Unit = lock.withLock {
        if (writeFailures-- > 0) error("The store is full.")
        change()
    }
}
