package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleMetadata
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class BrandPricingIssueCycleTestHelper @Inject internal constructor(
    private val factory: DbBrandPricingIssueCycle.Factory,
    private val transactor: Transactor,
) {
    fun createOpenMsrpCycle(brandToken: Token<BRAND>, windowStart: DateTime, actionDeadlineAt: DateTime) {
        createCycle(
            brandToken = brandToken,
            program = PricingProgram.MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    fun createCycle(
        brandToken: Token<BRAND>,
        program: PricingProgram,
        windowStart: DateTime,
        windowEnd: DateTime? = null,
        actionDeadlineAt: DateTime? = null,
        cooldownBlockExpiresAt: DateTime? = null,
        cooldownStartsAt: DateTime? = null,
        firstCaptureAt: DateTime? = null,
        lastCaptureAt: DateTime? = null,
        sourceAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null,
        closeReason: BrandPricingIssueCycleCloseReason? = null,
        countAsViolation: Boolean = false,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = transactor.callPrimary { session ->
        factory.create(
            session = session,
            brandToken = brandToken,
            program = program,
            windowStart = windowStart,
            computedAt = windowStart,
            sourceAuditToken = sourceAuditToken?.id,
            firstCaptureAt = firstCaptureAt,
            lastCaptureAt = lastCaptureAt,
            windowEnd = windowEnd,
            cooldownStartsAt = cooldownStartsAt,
            actionDeadlineAt = actionDeadlineAt,
            closeReason = closeReason,
            countAsViolation = countAsViolation,
            metadata = BrandPricingIssueCycleMetadata(cooldownBlockExpiresAt = cooldownBlockExpiresAt),
        ).token
    }

    fun findActionDeadlineAt(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, cycleToken).actionDeadlineAt
        }

    fun findCooldownBlockExpiresAt(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, cycleToken).metadata.cooldownBlockExpiresAt
        }
}
