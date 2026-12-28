package com.erfangholami.solidservices.ipc;

/**
 * The one callback every IPC verb that answers with a list of values uses.
 *
 * Identical in shape to ISolidParcelableCallback — the Bundle under `IpcEnvelope.KEY_VALUE`
 * carries a ParcelableArrayList instead of a single Parcelable. Kept as its own interface so
 * the cardinality of a verb's answer is visible in the AIDL signature rather than only in the
 * SDK that reads it.
 *
 * Build the Bundle with `IpcEnvelope.ofList` and read it with `IpcEnvelope.parcelableList`.
 */
interface ISolidParcelableListCallback {
    void onResult(in @nullable Bundle result);
    void onError(int errorCode, String errorMessage);
}
