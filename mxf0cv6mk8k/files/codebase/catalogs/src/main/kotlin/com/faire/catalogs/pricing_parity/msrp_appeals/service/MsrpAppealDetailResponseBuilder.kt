package com.faire.catalogs.pricing_parity.msrp_appeals.service
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealDetailsResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealProductOption
import kotlin.math.roundToInt

private const val BASIS_POINTS_PER_WHOLE = 10_000

/**
 * Assembles [MsrpAppealDetailsResponse] from the paged issue rows and their pre-fetched supporting
 * data. All logic is pure (no I/O), making this straightforward to unit-test.
 */
internal object MsrpAppealDetailResponseBuilder {

    /**
     * Builds the per-appeal detail response. Supporting maps are optional so that an empty-page
     * response can be assembled with only the envelope fields.
     */
    fun buildResponse(
        session: ReadSession,
        dbAppeal: DbCatalogMsrpViolationAppeal,
        dbIssuePage: QueryResultWithTotalCount<DbCatalogMispricingResolutionFeedbackIssue>,
        pageNumber: Int,
        pageSize: Int,
        productUniversePricesByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice> =
            mapOf(),
        productNamesByToken: Map<Token<PRODUCT>, String> = mapOf(),
        optionNamesByToken: Map<Token<PRODUCT_OPTION>, String> = mapOf(),
        faireMsrpPricesByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney?> = mapOf(),
        feedbackReasons: List<CatalogMispricingResolutionReason> = listOf(),
        feedbackTextReason: String? = null,
        source: MispricingIssueSource? = null,
        approvalThresholdPct: Double? = null,
    ): MsrpAppealDetailsResponse {
        val productOptions = dbIssuePage.results.map { issue ->
            val priceToken = issue.productUniverseProductOptionPriceToken
            val price = productUniversePricesByToken[priceToken]
            val optionToken = price?.productOptionToken
            val productToken = price?.productToken
            MsrpAppealProductOption(
                productOptionToken = optionToken?.id,
                productUniverseProductOptionPriceToken = priceToken.id,
                productToken = productToken?.id,
                faireMsrpPrice = optionToken?.let { faireMsrpPricesByOptionToken[it] },
                isResolved = price?.status in ProductUniverseProductOptionPriceStatus.RESOLVED_APPEAL_STATUSES,
                brandProvidedUrl = issue.productUrl,
                productName = productToken?.let { productNamesByToken[it] },
                productOptionName = optionToken?.let { optionNamesByToken[it] },
                brandSourcePrice = price?.referenceMsrp,
                sourceUrl = price?.sourceUrl,
                sourceProductOptionName = price?.sourceProductOptionName,
            )
        }

        val paginationData = dbIssuePage.createPaginationData(
            pageNumber = pageNumber.toLong(),
            pageSize = pageSize.toLong(),
        )

        return MsrpAppealDetailsResponse(
            paginationData = paginationData,
            msrpAppealProductOptions = productOptions,
            brandNote = feedbackTextReason,
            adminNote = dbAppeal.adminNote,
            decision = dbAppeal.decision?.toAppealDecision(),
            reasons = feedbackReasons.map { it.toMispricingFeedbackReason() },
            brandToken = dbAppeal.brandToken.id,
            source = source,
            approvalThresholdBps = approvalThresholdPct
                ?.takeIf { it in 0.0..1.0 }
                ?.let { (it * BASIS_POINTS_PER_WHOLE).roundToInt() },
        )
    }
}
