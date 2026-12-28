package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.InternalSolidApi
import com.erfangholami.solidservices.core.access.AclAuthorization
import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.access.SolidACLResource
import com.erfangholami.solidservices.core.result.SolidError
import com.erfangholami.solidservices.core.result.SolidErrorCode
import com.erfangholami.solidservices.core.result.SolidResult
import com.erfangholami.solidservices.core.result.isFinalAnswer
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.core.util.getETag
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.resources.SolidResourceManager
import com.erfangholami.solidservices.resources.read
import kotlin.uuid.Uuid

@InternalSolidApi
public class WacBackend(private val rm: SolidResourceManager) : AccessBackend {

    private companion object {
        const val MAX_ANCESTOR_WALK = 32

        val OWNER_MODES = setOf(ACL.READ, ACL.WRITE, ACL.CONTROL)
    }

    override suspend fun grant(
        webId: String,
        resourceUri: String,
        mode: ShareMode,
        receiver: ShareReceiver,
        isContainer: Boolean,
        includeImpliedModes: Boolean,
    ): Unit = change(webId, resourceUri, isContainer, receiver) { aclUri ->
        AclAuthorization(
            subject = "$aclUri#share-${Uuid.random()}",
            accessTo = listOf(resourceUri),
            default = if (isContainer) listOf(resourceUri) else emptyList(),
            modes = if (includeImpliedModes) mode.impliedAclModes() else setOf(mode.toAclPredicate()),
            agents = listOfNotNull((receiver as? ShareReceiver.WebIdReceiver)?.webId),
            agentClasses = if (receiver is ShareReceiver.Public) listOf(receiver.toRdfSubject()) else emptyList(),
            agentGroups = listOfNotNull((receiver as? ShareReceiver.GroupReceiver)?.groupUri),
        )
    }

    override suspend fun revoke(
        webId: String,
        resourceUri: String,
        receiver: ShareReceiver,
        isContainer: Boolean,
    ): Unit = change(webId, resourceUri, isContainer, receiver)

    override suspend fun listAccess(
        webId: String,
        resourceUri: String,
    ): List<ReceiverAccess> {
        val read = readAcl(webId, resourceUri)
        val access = mutableListOf<ReceiverAccess>()
        val rules = if (read.exists) {
            read.acl.getAuthorizations()
        } else {
            inheritedRules(webId, resourceUri, read.aclUri, isContainer = resourceUri.endsWith("/"))
        }
        rules.forEach { auth ->
            val applies =
                auth.accessTo.any { IriUtils.sameIri(it, resourceUri) } ||
                        auth.default.any { IriUtils.sameIri(it, resourceUri) }
            if (!applies) return@forEach

            val mode = ShareMode.strongest(auth.modes) ?: return@forEach

            auth.agents.forEach { agent ->
                if (!IriUtils.sameIri(agent, webId)) {
                    access += ReceiverAccess(ShareReceiver.WebIdReceiver(agent), mode)
                }
            }
            auth.agentGroups.forEach { g ->
                access += ReceiverAccess(ShareReceiver.GroupReceiver(g), mode)
            }
            auth.agentClasses.forEach { c ->
                if (IriUtils.sameIri(c, ShareReceiver.Public.toRdfSubject())) {
                    access += ReceiverAccess(ShareReceiver.Public, mode)
                }
            }
        }
        return access.strongestByReceiver()
    }

    override suspend fun ensureOwnerOnly(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    ): Unit = changeRules {
        val read = readAcl(webId, targetUri)
        val rules = read.acl.getAuthorizations()
        if (rules.isEmpty() || !rules.all { isOwnerRule(it, webId) }) {
            val rebuilt = SolidACLResource(read.aclUri)
            rebuilt.addAuthorization(ownerRule(webId, read.aclUri, targetUri, isContainer))
            rm.writeRules(webId, read.aclUri, rebuilt.getAllQuads(), ifMatch = read.etag)
        }
    }

    override suspend fun reclaimOwnerControl(
        webId: String,
        targetUri: String,
        isContainer: Boolean,
    ): Unit = change(webId, targetUri, isContainer)

    private suspend fun change(
        webId: String,
        resourceUri: String,
        isContainer: Boolean,
        receiver: ShareReceiver? = null,
        newRule: ((aclUri: String) -> AclAuthorization)? = null,
    ): Unit = changeRules {
        val read = readAcl(webId, resourceUri)
        val rules = if (read.exists) read.acl.getAuthorizations() else inheritedRules(webId, resourceUri, read.aclUri, isContainer)
        val ofOwner = rules.filter { isOwnerRule(it, webId) }
        val ofReceiver = if (receiver == null) emptyList() else (rules - ofOwner.toSet()).filter { ruleMatches(it, resourceUri, receiver) }

        val rebuilt = rebuildAcl(
            read, rules,
            dropSubjects = (ofOwner + ofReceiver).map { it.subject }.toSet(),
            newAuths = ofOwner.flatMap { narrowAuthorization(it, resourceUri, ShareReceiver.WebIdReceiver(webId)) } +
                    ofReceiver.flatMap { narrowAuthorization(it, resourceUri, checkNotNull(receiver)) } +
                    ownerRule(webId, read.aclUri, resourceUri, isContainer) +
                    listOfNotNull(newRule?.invoke(read.aclUri)),
        )
        rm.writeRules(webId, read.aclUri, rebuilt.getAllQuads(), ifMatch = read.etag)
    }

    private data class AclRead(
        val aclUri: String,
        val acl: SolidACLResource,
        val etag: String?,
        val exists: Boolean,
    )

    private fun rebuildAcl(
        read: AclRead,
        baseAuths: List<AclAuthorization>,
        dropSubjects: Set<String>,
        newAuths: List<AclAuthorization>,
    ): SolidACLResource {
        val preserved = read.acl.getAllQuads().filterNot { it.subject in dropSubjects }
        val rebuilt = SolidACLResource(read.aclUri, preserved, null)
        if (!read.exists) {
            baseAuths
                .filterNot { it.subject in dropSubjects }
                .forEach { rebuilt.addAuthorization(it) }
        }
        newAuths.forEach { rebuilt.addAuthorization(it) }
        return rebuilt
    }

    private suspend fun inheritedRules(
        webId: String,
        resourceUri: String,
        aclUri: String,
        isContainer: Boolean,
    ): List<AclAuthorization> {
        var container = parentContainerOf(resourceUri)
        repeat(MAX_ANCESTOR_WALK) {
            val current = container ?: return emptyList()
            val acl = aclOfContainer(webId, current)
            if (acl != null) {
                return acl.getAuthorizations()
                    .filter { rule -> rule.default.any { IriUtils.sameIri(it, current) } }
                    .mapIndexed { i, rule ->
                        rule.copy(
                            subject = "$aclUri#inherited-$i",
                            accessTo = listOf(resourceUri),
                            default = if (isContainer) listOf(resourceUri) else emptyList(),
                        )
                    }
            }
            container = parentContainerOf(current)
        }
        return emptyList()
    }

    private suspend fun aclOfContainer(webId: String, container: String): SolidACLResource? {
        val metadata = when (val head = rm.head(webId, container)) {
            is SolidResult.Success -> head.value
            is SolidResult.Failure -> if (head.error.isFinalAnswer) return null else throw head.error.asException()
        }
        return metadata.aclUri?.let { aclOrNull(webId, it) }
    }

    private suspend fun aclOrNull(webId: String, aclUri: String): SolidACLResource? =
        when (val read = rm.read<SolidACLResource>(webId, aclUri)) {
            is SolidResult.Success -> read.value
            is SolidResult.Failure -> if (read.error.code == SolidErrorCode.NOT_FOUND) null else throw read.error.asException()
        }

    private fun parentContainerOf(uri: String): String? {
        val trimmed = if (uri.endsWith("/")) uri.dropLast(1) else uri
        val schemeEnd = uri.indexOf("://")
        val lastSlash = trimmed.lastIndexOf('/')
        if (schemeEnd < 0 || lastSlash <= schemeEnd + 2) return null
        return trimmed.substring(0, lastSlash + 1)
    }

    private suspend fun readAcl(webId: String, resourceUri: String): AclRead {
        val aclUri = rm.head(webId, resourceUri).getOrThrow().aclUri
            ?: throw SolidError.UnsupportedAuthBackend(resourceUri, backend = "WAC").asException()
        val acl = aclOrNull(webId, aclUri)
            ?: return AclRead(aclUri, SolidACLResource(aclUri), etag = null, exists = false)
        return AclRead(aclUri, acl, acl.getHeaders().getETag(), exists = true)
    }

    private fun ownerRule(
        webId: String,
        aclUri: String,
        targetUri: String,
        isContainer: Boolean,
    ): AclAuthorization = AclAuthorization(
        subject = "$aclUri#owner",
        accessTo = listOf(targetUri),
        default = if (isContainer) listOf(targetUri) else emptyList(),
        modes = OWNER_MODES,
        agents = listOf(webId),
    )

    private fun isOwnerRule(auth: AclAuthorization, webId: String): Boolean =
        auth.agents.isNotEmpty() && auth.agents.all { IriUtils.sameIri(it, webId) } &&
                auth.agentClasses.isEmpty() && auth.agentGroups.isEmpty() && auth.origins.isEmpty() &&
                auth.modes.containsAll(OWNER_MODES)

    private fun narrowAuthorization(
        auth: AclAuthorization,
        resourceUri: String,
        receiver: ShareReceiver,
    ): List<AclAuthorization> {
        val accessToHasTarget = auth.accessTo.any { IriUtils.sameIri(it, resourceUri) }
        val defaultHasTarget = auth.default.any { IriUtils.sameIri(it, resourceUri) }
        val accessToOthers = auth.accessTo.filterNot { IriUtils.sameIri(it, resourceUri) }
        val defaultOthers = auth.default.filterNot { IriUtils.sameIri(it, resourceUri) }
        val hasOtherResources = accessToOthers.isNotEmpty() || defaultOthers.isNotEmpty()

        val agentsWithoutR = if (receiver is ShareReceiver.WebIdReceiver) {
            auth.agents.filterNot { IriUtils.sameIri(it, receiver.webId) }
        } else {
            auth.agents
        }
        val groupsWithoutR = if (receiver is ShareReceiver.GroupReceiver) {
            auth.agentGroups.filterNot { IriUtils.sameIri(it, receiver.groupUri) }
        } else {
            auth.agentGroups
        }
        val classesWithoutR = if (receiver is ShareReceiver.Public) {
            auth.agentClasses.filterNot {
                IriUtils.sameIri(it, ShareReceiver.Public.toRdfSubject())
            }
        } else {
            auth.agentClasses
        }
        val hasOtherSubjects =
            agentsWithoutR.isNotEmpty() || groupsWithoutR.isNotEmpty() || classesWithoutR.isNotEmpty()

        val result = mutableListOf<AclAuthorization>()
        if (hasOtherResources) {
            result += auth.copy(
                subject = "${auth.subject}-keepres",
                accessTo = accessToOthers,
                default = defaultOthers,
            )
        }
        if ((accessToHasTarget || defaultHasTarget) && hasOtherSubjects) {
            result += auth.copy(
                subject = "${auth.subject}-keepsubj",
                accessTo = if (accessToHasTarget) listOf(resourceUri) else emptyList(),
                default = if (defaultHasTarget) listOf(resourceUri) else emptyList(),
                agents = agentsWithoutR,
                agentClasses = classesWithoutR,
                agentGroups = groupsWithoutR,
            )
        }
        return result
    }

    private fun ruleMatches(
        auth: AclAuthorization,
        resourceUri: String,
        receiver: ShareReceiver,
    ): Boolean {
        val touchesResource =
            auth.accessTo.any { IriUtils.sameIri(it, resourceUri) } ||
                    auth.default.any { IriUtils.sameIri(it, resourceUri) }
        if (!touchesResource) return false
        return when (receiver) {
            is ShareReceiver.WebIdReceiver ->
                auth.agents.any { IriUtils.sameIri(it, receiver.webId) }

            is ShareReceiver.GroupReceiver ->
                auth.agentGroups.any { IriUtils.sameIri(it, receiver.groupUri) }

            is ShareReceiver.Public ->
                auth.agentClasses.any {
                    IriUtils.sameIri(it, ShareReceiver.Public.toRdfSubject())
                }
        }
    }
}
