package com.faire.catalogs.pricing_parity.msrp_appeals.service
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditAppealsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads and assembles the paginated list of MSRP violation appeals for a single brand.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListBrandMsrpAppealsService @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun listBrandMsrpAppeals(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
    ): MsrpAuditAppealsResponse {
        return transactor.callReplicaReadOnly { session ->
            val dbAppealPage = MsrpViolationAppealQueries.findByBrandTokenPaginated(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )

            val brandName = BrandQueries.getNameAndShopCurrencyByToken(session, brandToken).name

            if (dbAppealPage.results.isEmpty()) {
                return@callReplicaReadOnly MsrpAuditAppealResponseBuilder.buildResponse(
                    session = session,
                    dbAppealPage = dbAppealPage,
                    brandToken = brandToken,
                    brandName = brandName,
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                )
            }

            val pageFeedbackTokens = dbAppealPage.results.mapToSet { it.mispricingResolutionFeedbackToken }

            val reasonsByFeedbackToken = MispricingResolutionFeedbackQueries.findReasonsByTokens(
                session = session,
                tokens = pageFeedbackTokens,
            )
            val optionCountByFeedbackToken = MispricingResolutionFeedbackIssueQueries.countPriceStatusesByFeedbackTokens(
                session = session,
                feedbackTokens = pageFeedbackTokens,
                priceStatuses = ProductUniverseProductOptionPriceStatus.APPEAL_STATUSES +
                    ProductUniverseProductOptionPriceStatus.POST_APPEAL_STATUSES,
                isSelectedForReviewOnly = true,
            )

            val resolvedCountByFeedbackToken = MispricingResolutionFeedbackIssueQueries.countPriceStatusesByFeedbackTokens(
                session = session,
                feedbackTokens = pageFeedbackTokens,
                priceStatuses = ProductUniverseProductOptionPriceStatus.RESOLVED_APPEAL_STATUSES,
                isSelectedForReviewOnly = true,
            )

            val sourceByFeedbackToken = MispricingResolutionFeedbackIssueQueries
                .findEgregiousPriceSourcesByFeedbackTokens(
                    session = session,
                    feedbackTokens = pageFeedbackTokens,
                )
                .mapValues { (_, sources) ->
                    sources.singleOrNull()
                        ?.let { MispricingIssueSourceMappings.toMispricingIssueSource(it) }
                }

            MsrpAuditAppealResponseBuilder.buildResponse(
                session = session,
                dbAppealPage = dbAppealPage,
                brandToken = brandToken,
                brandName = brandName,
                reasonsByFeedbackToken = reasonsByFeedbackToken,
                optionCountByFeedbackToken = optionCountByFeedbackToken,
                resolvedCountByFeedbackToken = resolvedCountByFeedbackToken,
                sourceByFeedbackToken = sourceByFeedbackToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
        }
    }
}
