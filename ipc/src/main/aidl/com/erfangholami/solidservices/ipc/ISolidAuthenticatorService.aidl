package com.erfangholami.solidservices.ipc;

import com.erfangholami.solidservices.ipc.ISolidParcelableCallback;

/**
 * AIDL IPC contract for Solid authentication. Bound by the host app and consumed across
 * processes to check sign-in state, read the calling app's grant, and disconnect an account.
 * Results are delivered on the generic ISolidParcelableCallback, whose Bundle envelope is
 * described by `IpcEnvelope.kt`.
 * Third-party apps normally use the higher-level client SDK rather than binding here directly.
 */
interface ISolidAuthenticatorService {

    boolean hasLoggedIn();
    boolean isAppAuthorized(String webId);
    /** The calling app's AppGrant for webId, or an empty answer when it holds none. */
    void getAppGrant(String webId, ISolidParcelableCallback callback);
    void disconnectFromSolid(String webId, ISolidParcelableCallback callback);
}
