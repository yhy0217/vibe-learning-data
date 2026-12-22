package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val MAX_PRODUCT_OPTIONS_PER_RUN = 500

/**
 * Read-only fetcher that returns candidate prices to enqueue plus stale price tokens to invalidate.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewCandidatePriceFetcher @Inject internal constructor() {
    fun fetchCandidatePrices(session: ReadSession): MsrpReviewCandidateBatch {
        val productOptionTokens = ProductUniverseProductOptionPriceQueries.findProductOptionsWithUnqueuedPricesRequiringReview(
            session = session,
            maxProductOptions = MAX_PRODUCT_OPTIONS_PER_RUN,
        )
        if (productOptionTokens.isEmpty()) return MsrpReviewCandidateBatch.EMPTY

        val dbPricesByOption = ProductUniverseProductOptionPriceQueries.findUnqueuedPricesRequiringReviewByProductOptions(
            session = session,
            productOptionTokens = productOptionTokens,
        )
        if (dbPricesByOption.isEmpty()) return MsrpReviewCandidateBatch.EMPTY

        val latestPrices = mutableListOf<MsrpReviewCandidatePrice>()
        val stalePriceTokens = mutableSetOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        for ((_, rows) in dbPricesByOption) {
            val latest = rows.maxByOrNull { it.capturedAt } ?: continue
            latestPrices.add(
                MsrpReviewCandidatePrice(
                    priceToken = latest.token,
                    productOptionToken = latest.productOptionToken,
                    productToken = latest.productToken,
                    brandToken = latest.brandToken,
                    referenceMsrp = latest.referenceMsrp,
                    capturedAt = latest.capturedAt,
                ),
            )
            rows.asSequence().filter { it.token != latest.token }.mapTo(stalePriceTokens) { it.token }
        }
        return MsrpReviewCandidateBatch(
            latestPrices = latestPrices,
            stalePriceTokens = stalePriceTokens,
        )
    }
}

/** Snapshot of a price candidate consumed by the MSRP enqueue task. */
internal data class MsrpReviewCandidatePrice(
    val priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val referenceMsrp: FaireMoney,
    val capturedAt: DateTime,
)

/**
 * Snapshot of one read pass: prices to enqueue and stale price tokens to invalidate.
 */
internal data class MsrpReviewCandidateBatch(
    val latestPrices: List<MsrpReviewCandidatePrice>,
    val stalePriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
) {
    companion object {
        val EMPTY = MsrpReviewCandidateBatch(latestPrices = listOf(), stalePriceTokens = setOf())
    }
}
