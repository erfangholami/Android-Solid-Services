package com.erfangholami.solidservices.ipc;

import com.erfangholami.solidservices.core.resource.SolidNonRDFResource;
import com.erfangholami.solidservices.core.resource.SolidRDFResource;
import com.erfangholami.solidservices.ipc.ISolidParcelableCallback;
import com.erfangholami.solidservices.ipc.ISolidParcelableListCallback;

/**
 * AIDL IPC contract for Solid pod resource operations. Provides cross-process access to the
 * full resource surface — CRUD, head, patch, container listing, the derived container verbs
 * (exists / ensureContainer / probeAccess / listContainer / copy / move / rename) and
 * streaming reads and writes. Results are delivered on the two generic callbacks, ISolidParcelableCallback and
 * ISolidParcelableListCallback, whose Bundle envelope is described by
 * `IpcEnvelope.kt`.
 * Third-party apps normally use the higher-level client SDK rather than binding here directly.
 *
 * Two design notes:
 *
 * 1. The *derived* verbs are executed SERVER-SIDE. They are composed from several HTTP calls
 *    (a recursive copy walks a whole tree), so running them in the service costs one IPC
 *    round trip instead of N.
 *
 * 2. Streaming does NOT parcel the body — it would not survive the ~1 MB Binder transaction
 *    limit. Bytes travel through a pipe as a ParcelFileDescriptor, so a multi-megabyte
 *    download or upload never has to be materialised in memory on either side.
 */
interface ISolidResourceService {
    void getWebId(String webId, ISolidParcelableCallback callback);

    void head(String webId, String resourceUrl, ISolidParcelableCallback callback);

    void create(String webId, in SolidNonRDFResource resource, ISolidParcelableCallback callback);
    void createRdf(String webId, in SolidRDFResource resource, ISolidParcelableCallback callback);

    void read(String webId, String resourceUrl, ISolidParcelableCallback callback);
    void readRdf(String webId, String resourceUrl, ISolidParcelableCallback callback);
    void readContainer(String webId, String containerUrl, ISolidParcelableCallback callback);

    /** ifMatch is the ETag of the current server version; the update is rejected with a 412 if it does not match. */
    void update(String webId, in SolidNonRDFResource resource, String ifMatch, ISolidParcelableCallback callback);
    /** ifMatch is the ETag of the current server version; the update is rejected with a 412 if it does not match. */
    void updateRdf(String webId, in SolidRDFResource resource, String ifMatch, ISolidParcelableCallback callback);
    /** Applies an N3 Patch to the resource; patchBody must be a valid text/n3 patch document. */
    void patch(String webId, String resourceUrl, String patchBody, ISolidParcelableCallback callback);

    void delete(String webId, in SolidNonRDFResource resource, ISolidParcelableCallback callback);
    void deleteRdf(String webId, in SolidRDFResource resource, ISolidParcelableCallback callback);
    void deleteContainer(String webId, String containerUrl, ISolidParcelableCallback callback);

    /** true if the resource exists; a 404 is `false`, anything indeterminate is an error. */
    void exists(String webId, String uri, ISolidParcelableCallback callback);

    /** Creates the container and any missing ancestors, bottom-up. Idempotent. */
    void ensureContainer(String webId, String containerUri, ISolidParcelableCallback callback);

    /**
     * Reports the access the user effectively holds, from the resource's WAC-Allow header.
     * An indeterminate outcome arrives on onError — it is NOT AccessProbe.Denied.
     */
    void probeAccess(String webId, String uri, ISolidParcelableCallback callback);

    /**
     * Lists a container's direct children in a single GET. Pass enrichWithHead to also HEAD
     * each child (bounded concurrency) for servers that don't enrich the listing.
     */
    void listContainer(
        String webId,
        String containerUri,
        boolean enrichWithHead,
        ISolidParcelableListCallback callback
    );

    /** Copies a resource, or a whole container tree, to destinationUri. Not transactional. */
    void copy(String webId, String sourceUri, String destinationUri, ISolidParcelableCallback callback);

    /** Copy followed by a delete of the source. Not transactional. */
    void move(String webId, String sourceUri, String destinationUri, ISolidParcelableCallback callback);

    /** Moves a resource to a sibling name in the same container. */
    void rename(String webId, String sourceUri, String newName, ISolidParcelableCallback callback);

    /** Reads a world-readable resource with no Authorization header (e.g. a foreign WebID doc). */
    void readPublicRdf(String uri, ISolidParcelableCallback callback);

    /** Reads a world-readable binary with no Authorization header. */
    void readPublic(String uri, ISolidParcelableCallback callback);

    /** HEADs a world-readable resource with no Authorization header. */
    void headPublic(String uri, ISolidParcelableCallback callback);

    /** PUTs an opaque body. ifMatch: null = unconditional, "*" = must exist, ETag = CAS. */
    void putRaw(
        String webId,
        String uri,
        String contentType,
        in byte[] body,
        @nullable String ifMatch,
        @nullable String linkHeader,
        ISolidParcelableCallback callback
    );

    /** POSTs an opaque body to a container; returns the server-allocated Location. */
    void post(
        String webId,
        String uri,
        String contentType,
        in byte[] body,
        in @nullable Bundle additionalHeaders,
        ISolidParcelableCallback callback
    );

    /**
     * Creates a member by POSTing to the container, letting the server allocate the URI.
     * Needs only Append (not Write), so an add-only recipient can contribute to a shared
     * container. Returns the allocated Location.
     */
    void createInContainer(
        String webId,
        String containerUri,
        in SolidNonRDFResource resource,
        ISolidParcelableCallback callback
    );

    /** RDF flavour of createInContainer. */
    void createInContainerRdf(
        String webId,
        String containerUri,
        in SolidRDFResource resource,
        ISolidParcelableCallback callback
    );

    /**
     * Opens the resource body as a live stream. The service pipes the bytes across; the
     * caller reads the returned descriptor and must close it.
     */
    void readStream(String webId, String uri, ISolidParcelableCallback callback);

    /**
     * Writes a resource by streaming its body from the supplied descriptor.
     *
     * Pass contentLength = -1 when unknown. The service spools the incoming bytes to a
     * temporary file before uploading, because a pipe can only be read once and the HTTP
     * request may legitimately be re-sent (DPoP-nonce priming, token refresh).
     */
    void writeStream(
        String webId,
        String uri,
        String contentType,
        long contentLength,
        in ParcelFileDescriptor source,
        @nullable String ifMatch,
        ISolidParcelableCallback callback
    );
}
