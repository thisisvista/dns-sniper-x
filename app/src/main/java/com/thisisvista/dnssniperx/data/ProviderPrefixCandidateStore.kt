package com.thisisvista.dnssniperx.data

/** Stores provider-prefix candidates with explicit ASN evidence and no DNS-health claim. */
class ProviderPrefixCandidateStore(private val dao: ResolverDao) {
    suspend fun persist(
        batch: ProviderPrefixDiscovery.Batch,
        state: ProviderDiscoveryStateEntity? = null,
        runId: String,
        providerIds: Set<String>,
        runStartedAt: Long
    ): Int {
        if (batch.candidates.isEmpty()) {
            dao.persistProviderDiscoveryBatch(emptyList(), emptyList(), emptyList(), state)
            return 0
        }
        val collectedAt = System.currentTimeMillis()
        val resolvers = batch.candidates.map { candidate ->
            ResolverEntity(
                address = candidate.address,
                port = 53,
                source = SOURCE_NAME,
                collectedAt = collectedAt,
                status = "NOT_TESTED",
                note = "Provider candidate AS${candidate.asn}, ${candidate.cidr}; DNS not tested"
            )
        }

        val sources = batch.candidates
            .distinctBy { it.providerId to it.asn }
            .map { candidate ->
                ResolverSourceEntity(
                    sourceId = "${ProviderPrefixDiscovery.RIPESTAT_SOURCE_ID_PREFIX}${candidate.providerId}",
                    displayName = "RIPEstat announced prefixes (AS${candidate.asn})",
                    sourceType = "ASN_ROUTING_DISCOVERY",
                    sourceUrl = "https://stat.ripe.net/data/announced-prefixes/data.json?resource=AS${candidate.asn}",
                    providerId = candidate.providerId,
                    countryCode = "IR",
                    trustLevel = "ROUTING_DATA"
                )
            }

        val evidence = batch.candidates.map { candidate ->
            ResolverEvidenceEntity(
                address = candidate.address,
                port = 53,
                sourceId = "${ProviderPrefixDiscovery.RIPESTAT_SOURCE_ID_PREFIX}${candidate.providerId}",
                providerId = candidate.providerId,
                collectedAt = collectedAt,
                evidenceType = EvidenceType.REGISTRY_PREFIX,
                ownershipStatus = OwnershipStatus.CANDIDATE,
                evidenceDetails = "country=IR;provider=${candidate.providerId};asn=AS${candidate.asn};cidr=${candidate.cidr};source=RIPEstat"
            )
        }

        // A process interruption cannot leave resolver rows without their provenance
        // or attach provider evidence only partially.
        val run = DiscoveryRunEntity(
            runId = runId,
            providerIds = providerIds.toSortedSet().joinToString(","),
            startedAt = runStartedAt,
            completedAt = runStartedAt.takeIf { batch.complete }?.let { collectedAt }
        )
        val runCandidates = batch.candidates.map { candidate ->
            DiscoveryRunCandidateEntity(
                runId = runId,
                address = candidate.address,
                port = 53,
                providerId = candidate.providerId,
                asn = candidate.asn,
                cidr = candidate.cidr.asText(),
                discoveredAt = collectedAt
            )
        }
        return dao.persistProviderDiscoveryBatch(
            resolvers = resolvers,
            sources = sources,
            evidence = evidence,
            state = state,
            discoveryRun = run,
            runCandidates = runCandidates
        )
    }

    companion object {
        const val SOURCE_NAME = "provider-asn-prefix-sample"
    }
}
