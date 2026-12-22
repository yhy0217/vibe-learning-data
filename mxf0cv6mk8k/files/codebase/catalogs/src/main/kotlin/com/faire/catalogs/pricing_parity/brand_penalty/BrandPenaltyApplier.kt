package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.ApplyBrandPenaltyRequest
import com.faire.brands.proto.ApplyBrandPenaltyResponse.Outcome
import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.brands.proto.BrandPenaltyReason
import com.faire.brands.proto.BrandPenaltySource
import com.faire.brands.proto.BrandPenaltyType
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.executeCatching
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private val PENALTY_TYPE = BrandPenaltyType.SEARCH_DOWNRANK

@Singleton
internal class BrandPenaltyApplier @Inject constructor(
    private val brandPenaltyClient: BrandPenaltyRPCServiceClient,
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun apply(
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>,
        countedCycles: List<BrandPricingIssueCycle>,
    ) {
        check(!transactor.inTransaction()) { "Can't call the brands service from a transaction" }
        val reason = reasonFor(programs)
        val (newestCycle, evidenceAsOf) = countedCycles
            .map { it to requireNotNull(it.windowEnd) { "Counted cycle ${it.token} is open" } }
            .maxBy { (_, closedAt) -> closedAt }
        val idempotencyKey = "${reason.name}:${newestCycle.token.id}:${PENALTY_TYPE.name}"

        val response = brandPenaltyClient.ApplyPenalty().executeCatching(
            ApplyBrandPenaltyRequest(
                brandToken = brandToken.id,
                penaltyType = PENALTY_TYPE,
                reason = reason,
                source = BrandPenaltySource.CATALOGS_PRICING_PARITY,
                sourceRefs = countedCycles.map { it.token.id },
                evidenceAsOf = evidenceAsOf.millis,
                startsAt = clock.currentTimeMillis(),
                endsAt = null,
                idempotencyKey = idempotencyKey,
            ),
        ).getOrThrow()
        val logDetails = mapOf(
            "brandToken" to brandToken.id,
            "reason" to reason.name,
            "idempotencyKey" to idempotencyKey,
            "penaltyToken" to response.penaltyToken.orEmpty(),
            "outcome" to response.outcome?.name.orEmpty(),
        )
        when (response.outcome) {
            Outcome.CREATED, Outcome.ALREADY_EXISTS -> logger.info("brand_penalty_applied", logDetails)
            Outcome.SUPPRESSED_BY_REMOVAL -> logger.info("brand_penalty_suppressed_by_removal", logDetails)
            Outcome.OUTCOME_UNKNOWN, null -> error("Unexpected ApplyPenalty outcome ${response.outcome}")
        }
    }

    private fun reasonFor(programs: Set<PricingProgram>): BrandPenaltyReason = when (programs) {
        setOf(WSP_ENFORCEMENT) -> BrandPenaltyReason.WSP_REPEAT_VIOLATOR
        setOf(MSRP_ENFORCEMENT) -> BrandPenaltyReason.MSRP_REPEAT_VIOLATOR
        setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT) -> BrandPenaltyReason.COMBINED_REPEAT_VIOLATOR
        else -> throw IllegalArgumentException("No repeat-violator reason for programs $programs")
    }
}
