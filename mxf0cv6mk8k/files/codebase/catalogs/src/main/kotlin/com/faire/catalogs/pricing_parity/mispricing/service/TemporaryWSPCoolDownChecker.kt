package com.faire.catalogs.pricing_parity.mispricing.service

import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.InMemoryCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.PricingReviewState.BRAND_OUTREACH
import com.faire.proto.pricing_parity.PricingReviewState.IN_INITIAL_REVIEW
import com.faire.proto.pricing_parity.PricingReviewState.IN_SECONDARY_REVIEW
import com.faire.proto.pricing_parity.PricingReviewState.REVIEWS_COMPLETED
import com.faire.proto.pricing_parity.ViolationState.IN_REVIEW
import com.faire.proto.pricing_parity.ViolationState.NEEDS_REVIEW
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private val OPS_REVIEW_STATES = setOf(IN_INITIAL_REVIEW, IN_SECONDARY_REVIEW, REVIEWS_COMPLETED)

private val UNRESOLVED_VIOLATION_STATES = setOf(NEEDS_REVIEW, IN_REVIEW)

private const val COOL_DOWN_WINDOW_DAYS = 90

/**
 * Whether a brand is inside a WSP cool-down window that should block new MSRP issue creation.
 *
 * Temporary until the `brand_pricing_issue_cycles` table is fully built and can answer "does this
 * brand have an open WSP cycle?" directly; this class reads the replicated WSP tables instead.
 * It replaces the monolith `findBrandsWithActiveAudit` gate, whose review-state set matched 12,760
 * brands where only 47 had a genuinely open cycle: `BRAND_OUTREACH` is the terminal state of every
 * audit (passers included), `CATALOG_REVIEW` audits are never advanced when a brand declares no
 * catalog, and silent audits were not filtered out.
 *
 * A brand is in cool-down when it has a non-silent DIRECT (WSP) audit matching any of:
 *  1. ops still reviewing it: [OPS_REVIEW_STATES] and not paused in the review queue;
 *  2. created within [COOL_DOWN_WINDOW_DAYS], any review state (paused or not);
 *  3. [BRAND_OUTREACH] with pricing never verified and a deadline that has not passed;
 *  4. [BRAND_OUTREACH] with at least one violation still in [UNRESOLVED_VIOLATION_STATES];
 *  5. an appeal that has not been decided.
 *
 * The full brand set is computed once and held in memory for a day; being up to a day stale per pod
 * is acceptable for a gate that only decides whether to open a new issue.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class TemporaryWSPCoolDownChecker @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    inMemoryCacheProvider: InMemoryCacheProvider,
) {
    private val cache = inMemoryCacheProvider.getCache<Unit, Set<Token<BRAND>>>(
        cacheLoader = { loadCoolDownBrandTokens() },
        cacheName = "MsrpWspCoolDownBrands",
        recordMetrics = false,
        expireAfterWrite = Duration.ofDays(1),
        maxCacheSize = 1,
    )

    fun isInCoolDown(brandToken: Token<BRAND>): Boolean = brandToken in cache.get(Unit)

    private fun loadCoolDownBrandTokens(): Set<Token<BRAND>> {
        val now = clock.currentDateTime()
        val brandTokens = transactor.callReplicaReadOnly { session ->
            CatalogPricingViolationAuditQueries.findNonSilentUnpausedBrandTokensByReviewStates(
                session = session,
                reviewStates = OPS_REVIEW_STATES,
            ) + CatalogPricingViolationAuditQueries.findNonSilentBrandTokensCreatedOnOrAfter(
                session = session,
                createdAtOnOrAfter = now.minusDays(COOL_DOWN_WINDOW_DAYS),
            ) + CatalogPricingViolationAuditQueries.findNonSilentBrandTokensByReviewStateWithUnverifiedOpenDeadline(
                session = session,
                reviewState = BRAND_OUTREACH,
                deadlineAtOnOrAfter = now,
            ) + CatalogPricingViolationAuditQueries.findNonSilentBrandTokensByReviewStateWithViolationStates(
                session = session,
                reviewState = BRAND_OUTREACH,
                violationStates = UNRESOLVED_VIOLATION_STATES,
            ) + CatalogPricingViolationAuditQueries.findNonSilentBrandTokensByTokens(
                session = session,
                auditTokens = CatalogPricingViolationAuditAppealQueries.findAuditTokensWithUndecidedAppeal(
                    session = session,
                ),
            )
        }
        logger.info("msrp_wsp_cool_down_brands_loaded", mapOf("brandCount" to brandTokens.size))
        return brandTokens
    }
}
