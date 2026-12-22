package com.faire.catalogs.pricing_parity.msrp_appeals.service
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealDetailsResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads and assembles the per-appeal detail view: paginated per-option rows (selected for agent
 * review) joined against supporting data, plus the appeal envelope fields.
 *
 * All data loads run inside one read-only transaction.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetMsrpAppealDetailService @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) {
    fun getMsrpAppealDetail(
        appealToken: Token<MSRP_REVIEW_AUDIT_APPEAL>,
        pageNumber: Int,
        pageSize: Int,
    ): MsrpAppealDetailsResponse {
        val approvalThresholdPct = settings.get(MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT)
        return transactor.callPrimaryReadOnly { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByTokenOrNull(session, appealToken)
                ?: throw notFound(entityToken = appealToken, message = "MSRP appeal not found")

            val dbIssuePage = MispricingResolutionFeedbackIssueQueries
                .findSelectedForReviewByFeedbackTokenPaginated(
                    session = session,
                    feedbackToken = dbAppeal.mispricingResolutionFeedbackToken,
                    priceStatuses = ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES +
                        ProductUniverseProductOptionPriceStatus.POST_APPEAL_STATUSES,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )

            val dbFeedback = MispricingResolutionFeedbackQueries.findByTokenOrNull(
                session = session,
                token = dbAppeal.mispricingResolutionFeedbackToken,
            )

            val egregiousSourcesByFeedbackToken = MispricingResolutionFeedbackIssueQueries
                .findEgregiousPriceSourcesByFeedbackTokens(
                    session = session,
                    feedbackTokens = setOf(dbAppeal.mispricingResolutionFeedbackToken),
                )
            val source = egregiousSourcesByFeedbackToken[dbAppeal.mispricingResolutionFeedbackToken]
                ?.singleOrNull()
                ?.let { MispricingIssueSourceMappings.toMispricingIssueSource(it) }

            if (dbIssuePage.results.isEmpty()) {
                return@callPrimaryReadOnly MsrpAppealDetailResponseBuilder.buildResponse(
                    session = session,
                    dbAppeal = dbAppeal,
                    dbIssuePage = dbIssuePage,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                    feedbackReasons = dbFeedback?.reasons ?: listOf(),
                    feedbackTextReason = dbFeedback?.textReason,
                    source = source,
                    approvalThresholdPct = approvalThresholdPct,
                )
            }

            val priceTokens = dbIssuePage.results.mapToSet { it.productUniverseProductOptionPriceToken }
            val productUniversePricesByToken = ProductUniverseProductOptionPriceQueries.findByTokens(session, priceTokens)
                .associateBy { it.token }

            val productTokens = productUniversePricesByToken.values.mapToSet { it.productToken }
            val optionTokens = productUniversePricesByToken.values.mapToSet { it.productOptionToken }

            val productNamesByToken = ProductQueries.findNamesByTokens(session, productTokens)
            val optionNamesByToken = ProductOptionQueries.findUntranslatedNamesByTokens(session, optionTokens)

            val shopCurrency = BrandQueries.getNameAndShopCurrencyByToken(session, dbAppeal.brandToken).shopCurrency
            val faireMsrpPricesByOptionToken = ProductOptionPriceQueries.findRetailPricesByProductOptionTokens(
                session = session,
                productOptionTokens = optionTokens,
                currency = shopCurrency,
            )

            MsrpAppealDetailResponseBuilder.buildResponse(
                session = session,
                dbAppeal = dbAppeal,
                dbIssuePage = dbIssuePage,
                pageNumber = pageNumber,
                pageSize = pageSize,
                productUniversePricesByToken = productUniversePricesByToken,
                productNamesByToken = productNamesByToken,
                optionNamesByToken = optionNamesByToken,
                faireMsrpPricesByOptionToken = faireMsrpPricesByOptionToken,
                feedbackReasons = dbFeedback?.reasons ?: listOf(),
                feedbackTextReason = dbFeedback?.textReason,
                source = source,
                approvalThresholdPct = approvalThresholdPct,
            )
        }
    }
}
