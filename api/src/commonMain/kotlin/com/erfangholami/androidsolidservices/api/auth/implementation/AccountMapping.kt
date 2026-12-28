package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.auth.Profile
import com.erfangholami.androidsolidservices.shared.model.profile.SolidAccount

internal fun Profile.toAccount(): SolidAccount = SolidAccount(
    userInfo = userInfo,
    webId = webId,
    isAuthorized = session.isAuthorized,
    sessionError = session.error?.let { problem ->
        listOfNotNull(problem.error, problem.errorDescription).joinToString(": ").ifEmpty { null }
    },
    hasRefreshToken = session.refreshToken != null,
)
