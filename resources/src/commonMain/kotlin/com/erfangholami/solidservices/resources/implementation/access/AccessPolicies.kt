package com.erfangholami.solidservices.resources.implementation.access

import com.erfangholami.solidservices.core.access.ShareMode
import com.erfangholami.solidservices.core.access.ShareReceiver
import com.erfangholami.solidservices.core.util.IriUtils
import com.erfangholami.solidservices.core.vocab.ACL
import com.erfangholami.solidservices.core.vocab.ACP
import com.erfangholami.solidservices.core.vocab.RDF
import com.erfangholami.solidservices.rdf.RdfQuad
import kotlin.uuid.Uuid

private val OWNER_MODES = setOf(ACL.READ, ACL.WRITE, ACL.CONTROL)
private val POSITIVE_CONDITIONS = listOf(ACP.ALL_OF, ACP.ANY_OF)
private val CONDITIONS = POSITIVE_CONDITIONS + ACP.NONE_OF
private val LINKS_TO_ACCESS_CONTROLS = listOf(ACP.ACCESS_CONTROL, ACP.MEMBER_ACCESS_CONTROL)
private val VALUES_WITHOUT_LIMIT = setOf(ACP.PUBLIC_CLIENT, ACP.PUBLIC_ISSUER)

internal class AccessPolicies(private val acrUri: String, rules: List<RdfQuad>) {

    private val quads = rules.toMutableList()

    val rules: List<RdfQuad> get() = quads.toList()

    fun receivers(ownerWebId: String): List<ReceiverAccess> {
        val policies = policiesOf(LINKS_TO_ACCESS_CONTROLS)
        return policies.flatMap { policy ->
            agentsOf(policy)
                .filter { agent -> !IriUtils.sameIri(agent, ownerWebId) && mayAccept(policy, agent) }
                .flatMap { agent ->
                    val receiver = receiverOf(agent) ?: return@flatMap emptyList()
                    (values(policy, ACP.ALLOW) - modesDeniedTo(agent, policies))
                        .mapNotNull(ShareMode::fromAclPredicate)
                        .map { mode -> ReceiverAccess(receiver, mode) }
                }
        }.strongestByReceiver()
    }

    fun add(receiver: ShareReceiver, modes: Set<String>, isContainer: Boolean, name: String = Uuid.random().toString()) {
        val accessControl = "$acrUri#ac-$name"
        val policy = "$acrUri#policy-$name"
        val matcher = "$acrUri#matcher-$name"
        quads += RdfQuad(acrUri, ACP.ACCESS_CONTROL, accessControl)
        if (isContainer) quads += RdfQuad(acrUri, ACP.MEMBER_ACCESS_CONTROL, accessControl)
        quads += RdfQuad(accessControl, RDF.TYPE, ACP.ACCESS_CONTROL_TYPE)
        quads += RdfQuad(accessControl, ACP.APPLY, policy)
        quads += RdfQuad(policy, RDF.TYPE, ACP.POLICY)
        modes.forEach { quads += RdfQuad(policy, ACP.ALLOW, it) }
        quads += RdfQuad(policy, ACP.ALL_OF, matcher)
        quads += RdfQuad(matcher, RDF.TYPE, ACP.MATCHER)
        quads += RdfQuad(matcher, attributeOf(receiver), valueOf(receiver))
    }

    fun ensureOwner(webId: String, isContainer: Boolean) {
        val hasControl = policiesOf(listOf(ACP.ACCESS_CONTROL)).any { policy ->
            values(policy, ACP.ALLOW).containsAll(OWNER_MODES) &&
                    agentsOf(policy).any { IriUtils.sameIri(it, webId) } &&
                    surelyAccepts(policy, webId)
        }
        if (!hasControl) {
            add(ShareReceiver.WebIdReceiver(webId), OWNER_MODES, isContainer, name = "owner-${Uuid.random()}")
        }
    }

    fun remove(receiver: ShareReceiver, alsoDenials: Boolean) {
        val matchers = matchersInUse()
        quads.filter { it.predicate in POSITIVE_CONDITIONS && names(it.`object`, receiver) }
            .map { it.subject }
            .distinct()
            .forEach { policy ->
                if (alsoDenials || values(policy, ACP.DENY).isEmpty()) {
                    removeFrom(policy, receiver)
                } else if (values(policy, ACP.ALLOW).isNotEmpty()) {
                    removeFrom(moveAllowedModes(policy), receiver)
                }
            }
        val unused = matchers - matchersInUse()
        quads.removeAll { it.subject in unused }
    }

    fun describe(resourceUri: String) {
        listOf(
            RdfQuad(acrUri, RDF.TYPE, ACP.ACCESS_CONTROL_RESOURCE),
            RdfQuad(acrUri, ACP.RESOURCE, resourceUri),
        ).forEach { if (it !in quads) quads += it }
    }

    private fun removeFrom(policy: String, receiver: ShareReceiver) {
        POSITIVE_CONDITIONS.forEach { condition ->
            val matchers = values(policy, condition).filter { names(it, receiver) }
            matchers.forEach { matcher ->
                quads.removeAll { it.subject == policy && it.predicate == condition && it.`object` == matcher }
                val others = quads.filter { it.subject == matcher && !it.names(receiver) }
                if (others.any { it.predicate == attributeOf(receiver) }) {
                    val copy = "$acrUri#matcher-${Uuid.random()}"
                    quads += others.map { it.copy(subject = copy) }
                    quads += RdfQuad(policy, condition, copy)
                } else if (condition == ACP.ALL_OF) {
                    return removePolicy(policy)
                }
            }
            if (matchers.isNotEmpty() && values(policy, condition).isEmpty()) return removePolicy(policy)
        }
    }

    private fun moveAllowedModes(policy: String): String {
        val allowing = "$acrUri#policy-${Uuid.random()}"
        quads += quads.filter { it.subject == policy && it.predicate != ACP.DENY }.map { it.copy(subject = allowing) }
        quads += quads.filter { it.predicate == ACP.APPLY && it.`object` == policy }.map { it.copy(`object` = allowing) }
        quads.removeAll { it.subject == policy && it.predicate == ACP.ALLOW }
        return allowing
    }

    private fun removePolicy(policy: String) {
        val accessControls = quads.filter { it.predicate == ACP.APPLY && it.`object` == policy }.map { it.subject }
        quads.removeAll { it.subject == policy || (it.predicate == ACP.APPLY && it.`object` == policy) }
        val unused = accessControls.filter { values(it, ACP.APPLY).isEmpty() }
        quads.removeAll { it.subject in unused || (it.predicate in LINKS_TO_ACCESS_CONTROLS && it.`object` in unused) }
    }

    private fun mayAccept(policy: String, agent: String): Boolean =
        accepts(policy, matches = { mayMatch(it, agent) }, excludes = { surelyMatches(it, agent) })

    private fun surelyAccepts(policy: String, agent: String): Boolean =
        accepts(policy, matches = { surelyMatches(it, agent) }, excludes = { mayMatch(it, agent) })

    private fun accepts(policy: String, matches: (String) -> Boolean, excludes: (String) -> Boolean): Boolean {
        val allOf = values(policy, ACP.ALL_OF)
        val anyOf = values(policy, ACP.ANY_OF)
        return allOf.size + anyOf.size > 0 &&
                allOf.all(matches) &&
                (anyOf.isEmpty() || anyOf.any(matches)) &&
                values(policy, ACP.NONE_OF).none(excludes)
    }

    private fun mayMatch(matcher: String, agent: String): Boolean =
        values(matcher, ACP.AGENT).let { agents -> agents.isEmpty() || agents.any { covers(it, agent) } }

    private fun surelyMatches(matcher: String, agent: String): Boolean =
        values(matcher, ACP.AGENT).any { covers(it, agent) } && quads.none { quad ->
            quad.subject == matcher && quad.predicate != RDF.TYPE && quad.predicate != ACP.AGENT && quad.`object` !in VALUES_WITHOUT_LIMIT
        }

    private fun covers(named: String, agent: String): Boolean = when (named) {
        ACP.PUBLIC_AGENT -> true
        ACP.AUTHENTICATED_AGENT -> agent != ACP.PUBLIC_AGENT
        else -> IriUtils.sameIri(named, agent)
    }

    private fun modesDeniedTo(agent: String, policies: List<String>): Set<String> =
        policies.filter { surelyAccepts(it, agent) }.flatMap { values(it, ACP.DENY) }.toSet()

    private fun policiesOf(links: List<String>): List<String> =
        quads.filter { it.predicate in links }.flatMap { values(it.`object`, ACP.APPLY) }.distinct()

    private fun agentsOf(policy: String): List<String> =
        POSITIVE_CONDITIONS.flatMap { values(policy, it) }.flatMap { values(it, ACP.AGENT) }.distinct()

    private fun matchersInUse(): Set<String> = quads.filter { it.predicate in CONDITIONS }.map { it.`object` }.toSet()

    private fun names(matcher: String, receiver: ShareReceiver): Boolean = quads.any { it.subject == matcher && it.names(receiver) }

    private fun RdfQuad.names(receiver: ShareReceiver): Boolean =
        predicate == attributeOf(receiver) && IriUtils.sameIri(`object`, valueOf(receiver))

    private fun values(subject: String, predicate: String): List<String> =
        quads.filter { it.subject == subject && it.predicate == predicate }.map { it.`object` }

    private fun attributeOf(receiver: ShareReceiver): String = if (receiver is ShareReceiver.GroupReceiver) ACP.VC else ACP.AGENT

    private fun valueOf(receiver: ShareReceiver): String = when (receiver) {
        is ShareReceiver.WebIdReceiver -> receiver.webId
        is ShareReceiver.GroupReceiver -> receiver.groupUri
        ShareReceiver.Public -> ACP.PUBLIC_AGENT
    }

    private fun receiverOf(agent: String): ShareReceiver? = when {
        agent == ACP.PUBLIC_AGENT -> ShareReceiver.Public
        agent.startsWith(ACP.NAMESPACE) -> null
        else -> ShareReceiver.WebIdReceiver(agent)
    }
}
