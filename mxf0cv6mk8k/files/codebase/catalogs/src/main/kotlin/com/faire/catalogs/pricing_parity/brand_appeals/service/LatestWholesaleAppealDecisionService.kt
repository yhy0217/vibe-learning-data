package com.faire.catalogs.pricing_parity.brand_appeals.service

import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.pricing_parity.mispricing.service.PricingViolationDelistBlockedProductsResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val AUDIT_MAX_RESULTS = 500
private const val VIOLATION_MAX_RESULTS = 10_000
private const val SUBMISSION_WINDOW_SECONDS = 5

/**
 * Reads the brand's latest wholesale price appeal for the brand portal pricing dashboard from the catalogs
 * replicas of the backend pricing parity audit, appeal and violation tables, so a decision can lag the
 * backend by replication delay. One submission writes an appeal row on every audit that had open violations,
 * each stamped with `createdAt` (stored to the second) as it is saved, so the rows can straddle a second
 * boundary. The rows created within [SUBMISSION_WINDOW_SECONDS] of the latest one are read as one appeal and
 * combined by [WholesaleAppealCoverageResolver].
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class LatestWholesaleAppealDecisionService @Inject constructor(
    private val transactor: Transactor,
) {
    fun getLatestAppealDecision(brandToken: Token<BRAND>): BrandAppealDecision? {
        return transactor.callReplicaReadOnly { session ->
            val auditTokens = CatalogPricingViolationAuditQueries.findTokensByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = AUDIT_MAX_RESULTS,
            ).toSet()
            val dbAppeals = CatalogPricingViolationAuditAppealQueries.findByPricingViolationAuditTokens(
                session = session,
                pricingViolationAuditTokens = auditTokens,
                maxResults = AUDIT_MAX_RESULTS,
            )
            val submittedAt = dbAppeals.firstOrNull()?.createdAt ?: return@callReplicaReadOnly null
            val submissionStart = submittedAt.minusSeconds(SUBMISSION_WINDOW_SECONDS)
            val submissionAppeals = dbAppeals.filter { !it.createdAt.isBefore(submissionStart) }.map { dbAppeal ->
                WholesaleAppealCoverageResolver.AuditAppeal(
                    decision = dbAppeal.appealDecision,
                    decidedAt = dbAppeal.respondedAt,
                    violations = ProductOptionPriceViolationQueries.findByPricingViolationAuditToken(
                        session = session,
                        pricingViolationAuditToken = dbAppeal.pricingViolationAuditToken,
                        maxResults = VIOLATION_MAX_RESULTS,
                    ).map { violation ->
                        WholesaleAppealCoverageResolver.AppealViolation(
                            productToken = violation.productToken,
                            violationState = violation.violationState,
                            resolutionType = violation.resolutionType,
                            resolvedAt = violation.resolvedAt,
                            firstDelistedAt = violation.firstDelistedAt,
                        )
                    },
                )
            }

            val approved = WholesaleAppealCoverageResolver.submissionDecision(submissionAppeals) ==
                AppealDecision.APPROVED
            val blockedProductTokens = if (approved) {
                PricingViolationDelistBlockedProductsResolver.findDelistBlockedProductTokensForBrand(
                    session = session,
                    brandToken = brandToken,
                    productTokens = submissionAppeals
                        .flatMap { it.violations }
                        .filter { it.firstDelistedAt != null }
                        .mapToSet { it.productToken },
                )
            } else {
                setOf()
            }
            val coverage = WholesaleAppealCoverageResolver.resolve(submissionAppeals, blockedProductTokens)

            BrandAppealDecision(
                system = BrandAppealDecision.AppealSystem.WHOLESALE,
                status = coverage.decision.toStatus(),
                submittedAt = submittedAt.millis,
                decidedAt = coverage.decidedAt?.millis,
                expectedDecisionAt = AppealExpectedDecisionDateResolver.expectedDecisionAt(submittedAt).millis,
                productCount = coverage.productCount,
                visibilityRestoration = coverage.visibilityRestoration,
            )
        }
    }

    private fun AppealDecision?.toStatus(): BrandAppealDecision.Status = when (this) {
        AppealDecision.APPROVED -> BrandAppealDecision.Status.APPROVED
        AppealDecision.REJECTED -> BrandAppealDecision.Status.REJECTED
        AppealDecision.APPEAL_DECISION_UNKNOWN, null -> BrandAppealDecision.Status.IN_REVIEW
    }
}
