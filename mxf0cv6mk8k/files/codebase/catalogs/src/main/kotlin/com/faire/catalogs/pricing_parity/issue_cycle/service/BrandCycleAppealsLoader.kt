package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CYCLE_MAX_RESULTS = 500
private const val APPEAL_MAX_RESULTS = 500
private const val WSP_AUDIT_MAX_RESULTS = 500

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Loads a brand's MSRP and WSP appeals and links each to its pricing issue cycle with [CycleAppealLinker].
 * Shared by the admin pricing parity summary and cycle detail reads.
 *
 * Opens its own read-only primary transaction, so call it outside any transaction. The cycle, audit and appeal
 * queries are capped; a capped query logs `brand_cycle_appeals_query_capped` and the result is then partial, with
 * no other signal to the caller.
 *
 * MSRP `acceptedCount` counts the options selected for review whose price is in a resolved appeal status,
 * the same count as the brand's MSRP appeals page.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandCycleAppealsLoader @Inject constructor(
    private val transactor: Transactor,
) {
    fun load(brandToken: Token<BRAND>): BrandCycleAppeals {
        return transactor.callPrimaryReadOnly { session -> loadAndLink(session, brandToken) }
    }

    private fun loadAndLink(session: ReadSession, brandToken: Token<BRAND>): BrandCycleAppeals {
        val cycles = loadCapped(brandToken, "cycles", CYCLE_MAX_RESULTS) { maxResults ->
            BrandPricingIssueCycleQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = maxResults,
            )
        }.map { dbCycle ->
            CycleWindowSnapshot(
                token = dbCycle.token,
                program = dbCycle.program,
                windowStart = dbCycle.windowStart,
                windowEnd = dbCycle.windowEnd,
                sourceAuditToken = dbCycle.sourceAuditToken,
            )
        }
        val msrpAppeals = loadMsrpAppeals(session, brandToken)
        val wspAppeals = loadWspAppeals(session, brandToken)
        val deciderTokens = msrpAppeals.mapNotNullToSet { it.decidedByUserToken } +
            wspAppeals.mapNotNullToSet { it.decidedByUserToken }
        return CycleAppealLinker.link(
            brandToken = brandToken,
            cycles = cycles,
            msrpAppeals = msrpAppeals,
            wspAppeals = wspAppeals,
            userNamesByToken = UserQueries.findFullNamesByTokens(session, deciderTokens),
        )
    }

    private fun loadMsrpAppeals(session: ReadSession, brandToken: Token<BRAND>): List<MsrpAppealSnapshot> {
        val dbAppeals = loadCapped(brandToken, "msrpAppeals", APPEAL_MAX_RESULTS) { maxResults ->
            MsrpViolationAppealQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = maxResults,
            )
        }
        if (dbAppeals.isEmpty()) return listOf()

        val feedbackTokens = dbAppeals.mapToSet { it.mispricingResolutionFeedbackToken }
        val optionCountByFeedbackToken = MispricingResolutionFeedbackIssueQueries.countByFeedbackTokens(
            session = session,
            feedbackTokens = feedbackTokens,
        )
        val resolvedCountByFeedbackToken = MispricingResolutionFeedbackIssueQueries.countPriceStatusesByFeedbackTokens(
            session = session,
            feedbackTokens = feedbackTokens,
            priceStatuses = ProductUniverseProductOptionPriceStatus.RESOLVED_APPEAL_STATUSES,
            isSelectedForReviewOnly = true,
        )

        return dbAppeals.map { dbAppeal ->
            val feedbackToken = dbAppeal.mispricingResolutionFeedbackToken
            MsrpAppealSnapshot(
                token = dbAppeal.token,
                submittedAt = dbAppeal.createdAt,
                decision = dbAppeal.decision,
                decidedAt = dbAppeal.decidedAt,
                decidedByUserToken = dbAppeal.decidedByUserToken,
                optionCount = optionCountByFeedbackToken[feedbackToken]?.toInt() ?: 0,
                resolvedOptionCount = resolvedCountByFeedbackToken[feedbackToken]?.toInt() ?: 0,
            )
        }
    }

    private fun loadWspAppeals(session: ReadSession, brandToken: Token<BRAND>): List<WspAppealSnapshot> {
        val auditTokens = loadCapped(brandToken, "wspAudits", WSP_AUDIT_MAX_RESULTS) { maxResults ->
            CatalogPricingViolationAuditQueries.findTokensByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = maxResults,
            )
        }.toSet()
        val dbAppeals = loadCapped(brandToken, "wspAppeals", APPEAL_MAX_RESULTS) { maxResults ->
            CatalogPricingViolationAuditAppealQueries.findByPricingViolationAuditTokens(
                session = session,
                pricingViolationAuditTokens = auditTokens,
                maxResults = maxResults,
            )
        }
        if (dbAppeals.isEmpty()) return listOf()

        val violationCountByAuditToken = ProductOptionPriceViolationQueries.countByPricingViolationAuditTokens(
            session = session,
            pricingViolationAuditTokens = dbAppeals.mapToSet { it.pricingViolationAuditToken },
        )

        return dbAppeals.map { dbAppeal ->
            WspAppealSnapshot(
                token = dbAppeal.token,
                auditToken = dbAppeal.pricingViolationAuditToken,
                decision = dbAppeal.appealDecision,
                submittedAt = dbAppeal.createdAt,
                decidedAt = dbAppeal.respondedAt,
                decidedByUserToken = dbAppeal.adminToken,
                violationCount = violationCountByAuditToken[dbAppeal.pricingViolationAuditToken]?.toInt() ?: 0,
            )
        }
    }

    private fun <T> loadCapped(
        brandToken: Token<BRAND>,
        rows: String,
        maxResults: Int,
        load: (maxResults: Int) -> List<T>,
    ): List<T> {
        val results = load(maxResults)
        if (results.size < maxResults) return results
        logger.warn(
            "brand_cycle_appeals_query_capped",
            CustomLogDetails.metadata(
                "brandToken" to brandToken,
                "rows" to rows,
                "maxResults" to maxResults,
            ),
        )
        return results
    }
}
