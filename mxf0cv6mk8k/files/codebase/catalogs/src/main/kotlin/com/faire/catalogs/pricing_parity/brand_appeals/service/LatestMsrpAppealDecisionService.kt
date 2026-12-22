package com.faire.catalogs.pricing_parity.brand_appeals.service

import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision
import com.faire.proto.pricing_parity.brand_appeals.BrandAppealDecision.VisibilityRestoration
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads the brand's latest MSRP appeal for the brand portal pricing dashboard.
 *
 * `productCount` counts the distinct products whose price issues the brand appealed (the issues linked to the
 * appeal at submission). Under brand-level appeals the decision is applied to every open OVERPRICED issue of the
 * brand, including ones not linked to the appeal; those are not counted, because no record keeps which issues
 * were open when the decision was applied.
 *
 * MSRP downranking is applied by a daily job outside this service, so an approved appeal reports at most
 * [VisibilityRestoration.EXPECTED], using the same rule as the appeal-accepted email. Deadlines come from the
 * enforcement cycle that covered the submission, because approving the appeal closes that cycle; a later change
 * to the resolution deadline days setting can still shift them.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class LatestMsrpAppealDecisionService @Inject constructor(
    private val transactor: Transactor,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) {
    fun getLatestAppealDecision(brandToken: Token<BRAND>): BrandAppealDecision? {
        return transactor.callReplicaReadOnly { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByBrandToken(
                session = session,
                brandToken = brandToken,
                maxResults = 1,
            ).singleOrNull() ?: return@callReplicaReadOnly null

            val feedbackToken = dbAppeal.mispricingResolutionFeedbackToken
            val priceTokens = MispricingResolutionFeedbackIssueQueries.findPriceTokensByFeedbackTokens(
                session = session,
                feedbackTokens = setOf(feedbackToken),
            )[feedbackToken].orEmpty()
            val priceRows = ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
                session = session,
                brandToken = brandToken,
                productUniverseProductOptionPriceTokens = priceTokens,
            )

            BrandAppealDecision(
                system = BrandAppealDecision.AppealSystem.MSRP,
                status = dbAppeal.decision.toStatus(),
                submittedAt = dbAppeal.createdAt.millis,
                decidedAt = dbAppeal.decidedAt?.millis,
                expectedDecisionAt = AppealExpectedDecisionDateResolver.expectedDecisionAt(dbAppeal.createdAt).millis,
                productCount = priceRows.mapToSet { it.productToken }.size.toLong(),
                visibilityRestoration = visibilityRestoration(session, brandToken, dbAppeal, priceRows),
            )
        }
    }

    private fun visibilityRestoration(
        session: ReadSession,
        brandToken: Token<BRAND>,
        dbAppeal: DbCatalogMsrpViolationAppeal,
        priceRows: List<DbCatalogProductUniverseProductOptionPrice>,
    ): VisibilityRestoration {
        if (dbAppeal.decision != CatalogMsrpAppealDecision.APPROVED) return VisibilityRestoration.NOT_APPLICABLE

        val issueDeadlines = deadlineResolver.issueDeadlinesAt(session, brandToken, dbAppeal.createdAt)
        val restorationExpected = MsrpAppealDecisionEmailResolver.restorationExpected(
            listOf(
                MsrpAppealDecisionEmailResolver.DecidedAppeal(
                    decision = CatalogMsrpAppealDecision.APPROVED,
                    submittedAt = dbAppeal.createdAt,
                    priceRows = priceRows.map { row ->
                        MsrpAppealDecisionEmailResolver.AppealPriceRow(
                            isEgregious = row.isEgregious == true,
                            deadline = issueDeadlines.deadlineOf(row.readyForActionsAt),
                        )
                    },
                ),
            ),
        )
        return if (restorationExpected) VisibilityRestoration.EXPECTED else VisibilityRestoration.NOT_APPLICABLE
    }

    private fun CatalogMsrpAppealDecision?.toStatus(): BrandAppealDecision.Status = when (this) {
        null -> BrandAppealDecision.Status.IN_REVIEW
        CatalogMsrpAppealDecision.APPROVED -> BrandAppealDecision.Status.APPROVED
        CatalogMsrpAppealDecision.REJECTED -> BrandAppealDecision.Status.REJECTED
    }
}
