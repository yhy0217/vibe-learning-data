package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Marks non-queued `REVIEW_REQUIRED` price rows as `INVALID` via the
 * `DbCatalogProductUniverseProductOptionPrice` state machine, recording the [reviewStatus] reason
 * the row was taken out of the review pipeline.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceInvalidator @Inject internal constructor(private val clock: Clock) {
    /**
     * Re-fetches each price in [priceTokens] from the primary, filters to rows still in
     * `REVIEW_REQUIRED` (rows that already transitioned out between the read and the write are
     * left alone), and transitions the survivors to `INVALID`, stamping [reviewStatus] as the
     * reason they left the review pipeline.
     */
    fun markPricesInvalid(
        session: WriteSession,
        priceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus,
    ) {
        if (priceTokens.isEmpty()) return
        val dbPriceRows = ProductUniverseProductOptionPriceQueries.findReviewRequiredPricesByTokens(
            session = session,
            priceTokens = priceTokens,
        )
        for (dbPriceRow in dbPriceRows) {
            dbPriceRow.transitionStatus(session, ProductUniverseProductOptionPriceStatus.INVALID, clock)
            dbPriceRow.setReviewStatus(session, reviewStatus)
        }
        if (dbPriceRows.isNotEmpty()) {
            logger.info(
                "msrp_candidate_review_required_marked_invalid",
                mapOf("rowCount" to dbPriceRows.size, "reviewStatus" to reviewStatus.name),
            )
        }
    }
}
