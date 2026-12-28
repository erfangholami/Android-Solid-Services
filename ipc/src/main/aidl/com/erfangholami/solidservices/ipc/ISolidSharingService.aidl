package com.erfangholami.solidservices.ipc;

import com.erfangholami.solidservices.ipc.ISolidParcelableCallback;
import com.erfangholami.solidservices.ipc.ISolidParcelableListCallback;
import com.erfangholami.solidservices.sharing.model.CatalogEntry;
import com.erfangholami.solidservices.sharing.model.ShareNotification;
import com.erfangholami.solidservices.sharing.model.ShareRequest;

/**
 * AIDL IPC contract for Solid resource sharing. Manages the full sharing lifecycle across
 * processes: creating and revoking ACL-based shares, tracking given and received shares,
 * handling incoming share requests, and maintaining the owner's public catalog. Results are delivered on the two generic callbacks, ISolidParcelableCallback and
 * ISolidParcelableListCallback, whose Bundle envelope is described by
 * `IpcEnvelope.kt`. Third-party apps normally use the higher-level client SDK
 * rather than binding here directly.
 */
interface ISolidSharingService {

    void getStoredGivenShares(String webId, ISolidParcelableListCallback callback);

    void refreshGivenShares(String webId, ISolidParcelableListCallback callback);

    void getGivenSharesForResource(
        String webId,
        String resourceUri,
        ISolidParcelableListCallback callback
    );

    /** mode: the ShareMode ordinal (Read=0, Append=1, Write=2). receiverKind: ShareReceiver.KIND_* — WebID=0, group=1, public=2. receiverValue: the WebID or group URI when receiverKind targets a specific identity; null for public. Decode both with ShareMode.fromOrdinal / ShareReceiver.fromKindOrNull: these arrive from an exported service and may name values this build does not know. resourceType/resourceName mark a typed (entity) share — the entity's RDF class IRI and human title; null for plain resource shares. */
    void createShare(
        String webId,
        String resourceUri,
        int mode,
        int receiverKind,
        @nullable String receiverValue,
        boolean notifyReceiver,
        @nullable String resourceType,
        @nullable String resourceName,
        ISolidParcelableCallback callback
    );

    void updateShare(
        String webId,
        String resourceUri,
        int mode,
        int receiverKind,
        @nullable String receiverValue,
        @nullable String resourceType,
        @nullable String resourceName,
        ISolidParcelableCallback callback
    );

    void revokeShare(
        String webId,
        String resourceUri,
        int receiverKind,
        @nullable String receiverValue,
        ISolidParcelableCallback callback
    );

    /** Drops the index rows of a deleted resource (and, with includeDescendants, everything under it) without touching access control. Returns the removed rows. */
    void purgeGivenShares(
        String webId,
        String resourceUri,
        boolean includeDescendants,
        boolean notifyReceivers,
        ISolidParcelableListCallback callback
    );

    void getStoredReceivedShares(String webId, ISolidParcelableListCallback callback);

    void refreshReceivedShares(String webId, ISolidParcelableListCallback callback);

    void addReceivedShare(
        String webId,
        String resourceUri,
        @nullable String resourceType,
        @nullable String resourceName,
        ISolidParcelableCallback callback
    );

    void removeReceivedShare(
        String webId,
        String resourceUri,
        String ownerWebId,
        ISolidParcelableCallback callback
    );

    void getAccessGrants(
        String webId,
        ISolidParcelableListCallback callback
    );

    void acceptShareRequest(
        String webId,
        in ShareRequest request,
        ISolidParcelableCallback callback
    );

    void rejectShareRequest(
        String webId,
        in ShareRequest request,
        @nullable String reason,
        ISolidParcelableCallback callback
    );

    /** Rebuilds the given-shares index by scanning pod ACLs; use when the index may be out of sync. */
    void rebuildGivenIndex(String webId, ISolidParcelableListCallback callback);

    void publishCatalogEntry(
        String webId,
        in CatalogEntry entry,
        ISolidParcelableCallback callback
    );

    void removeCatalogEntry(
        String webId,
        String resourceUri,
        ISolidParcelableCallback callback
    );

    void getOwnerCatalog(
        String viewerWebId,
        String ownerWebId,
        ISolidParcelableListCallback callback
    );

    /** Strips every share from the resource, leaving it owner-only. */
    void makePrivate(String webId, String resourceUri, ISolidParcelableCallback callback);

    /** Re-asserts the owner's acl:Control on a resource whose ACL lost it. */
    void repairOwnerControl(String webId, String resourceUri, ISolidParcelableCallback callback);

    /**
     * Reconciles the received-shares index against inbox notifications: an Offer/Accept adds
     * a row, an Undo removes one. Returns the reconciled index.
     */
    void syncReceivedShares(
        String webId,
        in List<ShareNotification> notifications,
        ISolidParcelableListCallback callback
    );
}
