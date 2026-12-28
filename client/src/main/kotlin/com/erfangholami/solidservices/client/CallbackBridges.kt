package com.erfangholami.solidservices.client

import android.os.Bundle
import android.os.Parcelable
import com.erfangholami.solidservices.client.internal.CallbackBridge
import com.erfangholami.solidservices.client.internal.ServiceConnector
import com.erfangholami.solidservices.ipc.ISolidParcelableCallback
import com.erfangholami.solidservices.ipc.ISolidParcelableListCallback
import com.erfangholami.solidservices.ipc.booleanValue
import com.erfangholami.solidservices.ipc.parcelable
import com.erfangholami.solidservices.ipc.parcelableList
import com.erfangholami.solidservices.ipc.stringValue

internal fun <T> envelopeCallback(
    read: (Bundle?) -> T,
    onValue: (T) -> Unit,
    onFailure: (Int, String) -> Unit,
): ISolidParcelableCallback.Stub = object : ISolidParcelableCallback.Stub() {

    override fun onResult(result: Bundle?) = onValue(read(result))

    override fun onError(errorCode: Int, errorMessage: String) = onFailure(errorCode, errorMessage)
}

internal fun <T> envelopeListCallback(
    read: (Bundle?) -> T,
    onValue: (T) -> Unit,
    onFailure: (Int, String) -> Unit,
): ISolidParcelableListCallback.Stub = object : ISolidParcelableListCallback.Stub() {

    override fun onResult(result: Bundle?) = onValue(read(result))

    override fun onError(errorCode: Int, errorMessage: String) = onFailure(errorCode, errorMessage)
}

internal fun <T> envelopeBridge(
    bridge: CallbackBridge<T>,
    read: (Bundle?) -> T,
): ISolidParcelableCallback.Stub = envelopeCallback(
    read = { runCatching { read(it) } },
    onValue = { outcome -> outcome.onSuccess(bridge::onResult).onFailure(bridge::onFailure) },
    onFailure = bridge::onError,
)

internal fun <T> envelopeListBridge(
    bridge: CallbackBridge<T>,
    read: (Bundle?) -> T,
): ISolidParcelableListCallback.Stub = envelopeListCallback(
    read = { runCatching { read(it) } },
    onValue = { outcome -> outcome.onSuccess(bridge::onResult).onFailure(bridge::onFailure) },
    onFailure = bridge::onError,
)

internal fun <T : Parcelable> parcelableBridge(
    bridge: CallbackBridge<T?>,
    expected: Class<T>,
): ISolidParcelableCallback.Stub = envelopeBridge(bridge) { it.parcelable(expected) }

internal fun unitBridge(bridge: CallbackBridge<Unit>): ISolidParcelableCallback.Stub =
    envelopeBridge(bridge) { }

internal fun stringBridge(bridge: CallbackBridge<String>): ISolidParcelableCallback.Stub =
    envelopeBridge(bridge) { it.stringValue().orEmpty() }

internal fun nullableStringBridge(bridge: CallbackBridge<String?>): ISolidParcelableCallback.Stub =
    envelopeBridge(bridge) { it.stringValue() }

internal fun booleanBridge(bridge: CallbackBridge<Boolean>): ISolidParcelableCallback.Stub =
    envelopeBridge(bridge) { it.booleanValue() }

internal suspend fun <S : Any, T> ServiceConnector<S>.suspendEnvelope(
    read: (Bundle?) -> T,
    call: (S, ISolidParcelableCallback) -> Unit,
): T = await { service, bridge -> call(service, envelopeBridge(bridge, read)) }

internal suspend fun <S : Any, T : Parcelable> ServiceConnector<S>.suspendParcelable(
    expected: Class<T>,
    call: (S, ISolidParcelableCallback) -> Unit,
): T? = suspendEnvelope({ it.parcelable(expected) }, call)

internal suspend fun <S : Any, T : Parcelable> ServiceConnector<S>.suspendParcelableList(
    expected: Class<T>,
    call: (S, ISolidParcelableListCallback) -> Unit,
): List<T> = await { service, bridge ->
    call(service, envelopeListBridge(bridge) { it.parcelableList(expected) })
}

internal suspend fun <S : Any> ServiceConnector<S>.suspendUnit(
    call: (S, ISolidParcelableCallback) -> Unit,
): Unit = suspendEnvelope({ }, call)

internal suspend fun <S : Any> ServiceConnector<S>.suspendString(
    call: (S, ISolidParcelableCallback) -> Unit,
): String = suspendEnvelope({ it.stringValue().orEmpty() }, call)

internal suspend fun <S : Any> ServiceConnector<S>.suspendBoolean(
    call: (S, ISolidParcelableCallback) -> Unit,
): Boolean = suspendEnvelope({ it.booleanValue() }, call)
