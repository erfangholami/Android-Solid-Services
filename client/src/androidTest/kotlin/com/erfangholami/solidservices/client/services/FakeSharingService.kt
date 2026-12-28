package com.erfangholami.solidservices.client.services

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.erfangholami.solidservices.client.internal.fakes.CallLog
import com.erfangholami.solidservices.client.internal.fakes.Fixtures
import com.erfangholami.solidservices.ipc.ExceptionsErrorCode
import com.erfangholami.solidservices.ipc.ISolidParcelableCallback
import com.erfangholami.solidservices.ipc.ISolidParcelableListCallback
import com.erfangholami.solidservices.ipc.ISolidSharingService
import com.erfangholami.solidservices.ipc.IpcEnvelope
import com.erfangholami.solidservices.sharing.model.CatalogEntry
import com.erfangholami.solidservices.sharing.model.ShareNotification
import com.erfangholami.solidservices.sharing.model.ShareRequest

/**
 * Stands in for the host app's sharing service, hosted in `:fakehost`.
 *
 * It carries the **production fully-qualified name** on purpose: `ServiceConnector` builds its
 * Intent from a fixed class name and only the package is redirectable, so a fake is reachable
 * only if it answers to the same FQCN.
 *
 * The methods here carry the SDK's riskiest arguments: [ShareMode] and [ShareReceiver] are
 * flattened to bare integers by the client, so `mode`, `receiverKind` and `receiverValue` are
 * recorded verbatim for the tests to check against what was asked for.
 */
class FakeSharingService : Service() {

    private val binder = object : ISolidSharingService.Stub() {

        override fun getStoredGivenShares(webId: String?, callback: ISolidParcelableListCallback?) {
            record("getStoredGivenShares", "webId" to webId)
            callback.givenList(webId)
        }

        override fun refreshGivenShares(webId: String?, callback: ISolidParcelableListCallback?) {
            record("refreshGivenShares", "webId" to webId)
            callback.givenList(webId)
        }

        override fun getGivenSharesForResource(
            webId: String?,
            resourceUri: String?,
            callback: ISolidParcelableListCallback?,
        ) {
            record("getGivenSharesForResource", "webId" to webId, "resourceUri" to resourceUri)
            callback.givenList(webId)
        }

        override fun createShare(
            webId: String?,
            resourceUri: String?,
            mode: Int,
            receiverKind: Int,
            receiverValue: String?,
            notifyReceiver: Boolean,
            resourceType: String?,
            resourceName: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "createShare",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "mode" to mode,
                "receiverKind" to receiverKind,
                "receiverValue" to receiverValue,
                "notifyReceiver" to notifyReceiver,
                "resourceType" to resourceType,
                "resourceName" to resourceName,
            )
            callback.given(webId)
        }

        override fun updateShare(
            webId: String?,
            resourceUri: String?,
            mode: Int,
            receiverKind: Int,
            receiverValue: String?,
            resourceType: String?,
            resourceName: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "updateShare",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "mode" to mode,
                "receiverKind" to receiverKind,
                "receiverValue" to receiverValue,
                "resourceType" to resourceType,
                "resourceName" to resourceName,
            )
            callback.given(webId)
        }

        override fun revokeShare(
            webId: String?,
            resourceUri: String?,
            receiverKind: Int,
            receiverValue: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "revokeShare",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "receiverKind" to receiverKind,
                "receiverValue" to receiverValue,
            )
            callback.unit(webId)
        }

        override fun purgeGivenShares(
            webId: String?,
            resourceUri: String?,
            includeDescendants: Boolean,
            notifyReceivers: Boolean,
            callback: ISolidParcelableListCallback?,
        ) {
            record(
                "purgeGivenShares",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "includeDescendants" to includeDescendants,
                "notifyReceivers" to notifyReceivers,
            )
            callback.givenList(webId)
        }

        override fun getStoredReceivedShares(
            webId: String?,
            callback: ISolidParcelableListCallback?,
        ) {
            record("getStoredReceivedShares", "webId" to webId)
            callback.receivedList(webId)
        }

        override fun refreshReceivedShares(
            webId: String?,
            callback: ISolidParcelableListCallback?,
        ) {
            record("refreshReceivedShares", "webId" to webId)
            callback.receivedList(webId)
        }

        override fun addReceivedShare(
            webId: String?,
            resourceUri: String?,
            resourceType: String?,
            resourceName: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "addReceivedShare",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "resourceType" to resourceType,
                "resourceName" to resourceName,
            )
            if (failing(webId)) callback?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
            else callback?.onResult(IpcEnvelope.of(Fixtures.RECEIVED_SHARE))
        }

        override fun removeReceivedShare(
            webId: String?,
            resourceUri: String?,
            ownerWebId: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "removeReceivedShare",
                "webId" to webId,
                "resourceUri" to resourceUri,
                "ownerWebId" to ownerWebId,
            )
            callback.unit(webId)
        }

        override fun getAccessGrants(webId: String?, callback: ISolidParcelableListCallback?) {
            record("getAccessGrants", "webId" to webId)
            if (failing(webId)) callback?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
            else callback?.onResult(IpcEnvelope.ofList(listOf(Fixtures.ACCESS_GRANT)))
        }

        override fun acceptShareRequest(
            webId: String?,
            request: ShareRequest?,
            callback: ISolidParcelableCallback?,
        ) {
            record("acceptShareRequest", "webId" to webId, "request" to request)
            callback.given(webId)
        }

        override fun rejectShareRequest(
            webId: String?,
            request: ShareRequest?,
            reason: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record(
                "rejectShareRequest",
                "webId" to webId,
                "request" to request,
                "reason" to reason,
            )
            callback.unit(webId)
        }

        override fun rebuildGivenIndex(webId: String?, callback: ISolidParcelableListCallback?) {
            record("rebuildGivenIndex", "webId" to webId)
            callback.givenList(webId)
        }

        override fun publishCatalogEntry(
            webId: String?,
            entry: CatalogEntry?,
            callback: ISolidParcelableCallback?,
        ) {
            record("publishCatalogEntry", "webId" to webId, "entry" to entry)
            callback.unit(webId)
        }

        override fun removeCatalogEntry(
            webId: String?,
            resourceUri: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record("removeCatalogEntry", "webId" to webId, "resourceUri" to resourceUri)
            callback.unit(webId)
        }

        override fun getOwnerCatalog(
            viewerWebId: String?,
            ownerWebId: String?,
            callback: ISolidParcelableListCallback?,
        ) {
            record("getOwnerCatalog", "viewerWebId" to viewerWebId, "ownerWebId" to ownerWebId)
            if (failing(viewerWebId)) callback?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
            else callback?.onResult(IpcEnvelope.ofList(listOf(Fixtures.CATALOG_ENTRY)))
        }

        override fun makePrivate(
            webId: String?,
            resourceUri: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record("makePrivate", "webId" to webId, "resourceUri" to resourceUri)
            callback.unit(webId)
        }

        override fun repairOwnerControl(
            webId: String?,
            resourceUri: String?,
            callback: ISolidParcelableCallback?,
        ) {
            record("repairOwnerControl", "webId" to webId, "resourceUri" to resourceUri)
            callback.unit(webId)
        }

        override fun syncReceivedShares(
            webId: String?,
            notifications: MutableList<ShareNotification>?,
            callback: ISolidParcelableListCallback?,
        ) {
            record("syncReceivedShares", "webId" to webId, "notifications" to notifications)
            callback.receivedList(webId)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun record(method: String, vararg args: Pair<String, Any?>) =
        CallLog.record(applicationContext, method, *args)

    private fun failing(webId: String?) = webId == Fixtures.FAILING_WEB_ID

    private fun ISolidParcelableListCallback?.givenList(webId: String?) {
        if (failing(webId)) this?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
        else this?.onResult(IpcEnvelope.ofList(listOf(Fixtures.GIVEN_SHARE)))
    }

    private fun ISolidParcelableListCallback?.receivedList(webId: String?) {
        if (failing(webId)) this?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
        else this?.onResult(IpcEnvelope.ofList(listOf(Fixtures.RECEIVED_SHARE)))
    }

    private fun ISolidParcelableCallback?.given(webId: String?) {
        if (failing(webId)) this?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
        else this?.onResult(IpcEnvelope.of(Fixtures.GIVEN_SHARE))
    }

    private fun ISolidParcelableCallback?.unit(webId: String?) {
        if (failing(webId)) this?.onError(ERROR_CODE, Fixtures.ERROR_MESSAGE)
        else this?.onResult(IpcEnvelope.empty())
    }

    companion object {
        const val ERROR_CODE: Int = ExceptionsErrorCode.ACCESS_DENIED
    }
}
