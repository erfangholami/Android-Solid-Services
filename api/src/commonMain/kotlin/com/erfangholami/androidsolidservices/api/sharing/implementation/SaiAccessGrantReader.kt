package com.erfangholami.androidsolidservices.api.sharing.implementation

import com.erfangholami.androidsolidservices.api.resource.SolidResourceManager
import com.erfangholami.androidsolidservices.api.resource.read
import com.erfangholami.androidsolidservices.api.transport.addressOf
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import com.erfangholami.androidsolidservices.shared.model.resource.SolidRDFResource
import com.erfangholami.androidsolidservices.shared.model.sharing.AccessGrant
import com.erfangholami.androidsolidservices.shared.model.sharing.AccessGrantDirection
import com.erfangholami.androidsolidservices.shared.model.sharing.AccessGrantSource
import com.erfangholami.androidsolidservices.shared.model.sharing.AccessGrantStatus
import com.erfangholami.androidsolidservices.shared.model.sharing.ShareMode
import com.erfangholami.androidsolidservices.shared.util.IriUtils
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import com.erfangholami.androidsolidservices.shared.vocab.RDF
import com.erfangholami.androidsolidservices.shared.vocab.SAI

internal class SaiAccessGrantReader(private val rm: SolidResourceManager) {

    private companion object {
        private const val SAI_LOG_TAG = "SaiAccessGrantReader"
    }

    suspend fun readAccessGrants(webId: String): List<AccessGrant> =
        runCatching { crawl(webId) }
            .onFailure { t ->
                PlatformLog.warning(
                    SAI_LOG_TAG,
                    "readAccessGrants: SAI discovery failed for $webId; " +
                        "returning no SAI grants (authoritative grants come from the app indexes).",
                    t,
                )
            }
            .getOrDefault(emptyList())

    private suspend fun crawl(webId: String): List<AccessGrant> {
        val profile = rm.read<WebId>(webId, webId).getOrThrow()
        val registrySetUri = profile.findProperty(SAI.HAS_REGISTRY_SET)?.let(::addressOrNull)
        if (registrySetUri == null) {
            PlatformLog.info(SAI_LOG_TAG, "crawl: $webId advertises no interop:hasRegistrySet; no SAI grants.")
            return emptyList()
        }

        val registrySet = rm.read<SolidRDFResource>(webId, registrySetUri).getOrThrow()
        val agentRegistries = registrySet
            .findAllProperties(SAI.HAS_AGENT_REGISTRY)
            .mapNotNull(::addressOrNull)

        val grants = mutableListOf<AccessGrant>()
        agentRegistries.forEach { agentRegistryUri ->
            collectFromAgentRegistry(webId, agentRegistryUri, grants)
        }
        return grants
    }

    private suspend fun collectFromAgentRegistry(
        webId: String,
        agentRegistryUri: String,
        out: MutableList<AccessGrant>,
    ) {
        runCatching {
            val agentRegistry =
                rm.read<SolidRDFResource>(webId, agentRegistryUri).getOrThrow()
            val registrations = (
                agentRegistry.findAllProperties(SAI.HAS_SOCIAL_AGENT_REGISTRATION) +
                    agentRegistry.findAllProperties(SAI.HAS_APPLICATION_REGISTRATION)
                ).mapNotNull(::addressOrNull)
            registrations.forEach { registrationUri ->
                collectFromRegistration(webId, registrationUri, out)
            }
        }.onFailure { t ->
            PlatformLog.warning(SAI_LOG_TAG, "collectFromAgentRegistry: read failed for $agentRegistryUri; skipping.", t)
        }
    }

    private suspend fun collectFromRegistration(
        webId: String,
        registrationUri: String,
        out: MutableList<AccessGrant>,
    ) {
        runCatching {
            val registration =
                rm.read<SolidRDFResource>(webId, registrationUri).getOrThrow()
            val grantUris = registration
                .findAllProperties(SAI.HAS_ACCESS_GRANT)
                .mapNotNull(::addressOrNull)
            grantUris.forEach { grantUri ->
                runCatching { parseGrant(webId, grantUri)?.let(out::add) }
                    .onFailure { t ->
                        PlatformLog.warning(SAI_LOG_TAG, "collectFromRegistration: grant parse failed for $grantUri; skipping.", t)
                    }
            }
        }.onFailure { t ->
            PlatformLog.warning(SAI_LOG_TAG, "collectFromRegistration: read failed for $registrationUri; skipping.", t)
        }
    }

    private suspend fun parseGrant(webId: String, grantUri: String): AccessGrant? {
        val rdf = rm.read<SolidRDFResource>(webId, grantUri).getOrThrow()
        val grantSubject = rdf.getAllQuads()
            .firstOrNull { it.predicate == RDF.TYPE && it.`object` == SAI.ACCESS_GRANT }
            ?.subject
            ?: return null

        val grantee = rdf.findPropertyForSubject(grantSubject, SAI.GRANTEE) ?: return null
        val dataOwner = rdf.findPropertyForSubject(grantSubject, SAI.DATA_OWNER)
        val grantedAt = rdf.findPropertyForSubject(grantSubject, SAI.GRANTED_AT)

        val direction = when {
            IriUtils.sameIri(grantee, webId) -> AccessGrantDirection.RECEIVED
            dataOwner != null && IriUtils.sameIri(dataOwner, webId) -> AccessGrantDirection.GIVEN
            else -> AccessGrantDirection.RECEIVED
        }
        val counterpart = when (direction) {
            AccessGrantDirection.RECEIVED -> dataOwner ?: grantee
            else -> grantee
        }

        val dataGrantSubjects = rdf.findAllPropertiesForSubject(grantSubject, SAI.HAS_DATA_GRANT)
        val modeIris = (
            rdf.findAllPropertiesForSubject(grantSubject, SAI.ACCESS_MODE) +
                dataGrantSubjects.flatMap { rdf.findAllPropertiesForSubject(it, SAI.ACCESS_MODE) }
            ).toSet()
        val mode = ShareMode.strongest(modeIris) ?: ShareMode.READ

        val resourceUri = dataGrantSubjects
            .firstNotNullOfOrNull { rdf.findPropertyForSubject(it, SAI.HAS_DATA_INSTANCE) }
            ?: grantUri

        return AccessGrant(
            direction = direction,
            counterpartWebId = counterpart,
            resourceUri = resourceUri,
            mode = mode,
            status = AccessGrantStatus.ACTIVE,
            source = AccessGrantSource.SAI_REGISTRY,
            grantedAt = grantedAt,
            requestUri = null,
        )
    }

    private fun addressOrNull(value: String): String? = addressOf(value)
        .onFailure { PlatformLog.warning(SAI_LOG_TAG, "malformed IRI '$value'; skipping.", it.cause) }
        .getOrNull()
}
